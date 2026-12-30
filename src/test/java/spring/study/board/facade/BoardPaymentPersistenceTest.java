package spring.study.board.facade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.H2JpaTest;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.dto.AccountTransactionResponseDto;
import spring.study.account.entity.*;
import spring.study.account.facade.AccountApiFacade;
import spring.study.account.repository.AccountRepository;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.component.BoardDetailReader;
import spring.study.board.component.BoardPublisher;
import spring.study.board.component.BoardPurchases;
import spring.study.board.controller.BoardImgApiController;
import spring.study.board.dto.*;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardImgService;
import spring.study.board.service.BoardService;
import spring.study.comment.entity.Comment;
import spring.study.comment.service.CommentService;
import spring.study.common.component.TransactionRunner;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.entity.Follow;
import spring.study.follow.repository.FollowRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.organizer.PersonalOrganizer;
import spring.study.reply.entity.Reply;
import spring.study.reply.repository.ReplyRepository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static spring.study.payment.PaymentTestSupport.together;

@H2JpaTest
@Import({BoardPaymentApiFacade.class, BoardPurchases.class, BoardService.class, VisibilityAccessPolicy.class,
        AccountService.class, AccountTransactionService.class, TransactionAlerts.class, AccountApiFacade.class,
        TransactionRunner.class, BoardDetailReader.class, CommentService.class, FavoriteService.class,
        BoardBookmarkService.class, BoardImgService.class, BoardImgApiFacade.class, BoardPublisher.class, PersonalOrganizer.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BoardPaymentPersistenceTest {
    @MockitoBean spring.study.payment.PaymentApproval approval;
    @Autowired MemberRepository members;
    @Autowired AccountRepository accounts;
    @Autowired AccountTransactionService ledger;
    @Autowired AccountApiFacade accountApiFacade;
    @Autowired BoardPaymentApiFacade payments;
    @Autowired BoardPurchases purchases;
    @Autowired BoardService boards;
    @Autowired BoardDetailReader details;
    @Autowired VisibilityAccessPolicy visibility;
    @Autowired BoardImgService images;
    @Autowired BoardImgApiFacade photos;
    @Autowired FollowRepository follows;
    @Autowired BoardBookmarkService bookmarks;
    @Autowired PersonalOrganizer organizer;
    @Autowired CommentService comments;
    @Autowired ReplyRepository replies;
    @MockitoBean NotificationService notifications;
    @MockitoBean ImageS3Service storage;

    private Member seller, buyer;
    private Account source, payout;
    private Board post;
    private BoardPurchaseRequest request;

    @BeforeEach
    void prepare() {
        seller = member();
        buyer = member();
        source = account(buyer, 2_000L);
        payout = account(seller, 100L);
        post = listing();
        request = new BoardPurchaseRequest(post.getId(), source.getAccount(), 750L);
    }

    @Test
    void concurrentRetriesFromDifferentAccountsIssueOneReceiptAndNoReversibleTransfer() throws Exception {
        Account other = account(buyer, 2_000L);
        BoardPurchaseRequest second = new BoardPurchaseRequest(post.getId(), other.getAccount(), 750L);
        List<Map<?, ?>> receipts = together(() -> purchase(request), () -> purchase(second));
        assertThat(receipts.get(0).get("transactionId")).isEqualTo(receipts.get(1).get("transactionId"));
        assertThat(receipts).extracting(receipt -> (Boolean) receipt.get("alreadyPurchased"))
                .containsExactlyInAnyOrder(true, false);
        assertThat(balance(source) + balance(other)).isEqualTo(3_250L);
        assertThat(balance(payout)).isEqualTo(850L);
        verify(notifications, times(2)).createNotification(any(), anyString(), eq(Group.TRAN), anyString());
        assertThat(purchases.list(buyer, 0)).singleElement().satisfies(item -> {
            assertThat(item.boardId()).isEqualTo(post.getId());
            assertThat(item.amount()).isEqualTo(750L);
        });
        assertThat(ledger.findByAccount(payout, 0)).singleElement().satisfies(payment -> {
            assertThat(payment.getTransactionType()).isEqualTo(AccountTransactionType.PAYMENT);
            assertThat(payment.getTransactionStatus()).isEqualTo(AccountTransactionStatus.COMPLETED);
            assertThat(payment.getFee()).isZero();
            AccountTransactionResponseDto debit = new AccountTransactionResponseDto(payment, buyer);
            AccountTransactionResponseDto credit = new AccountTransactionResponseDto(payment, seller);
            assertThat(debit.isCancelable()).isFalse();
            assertThat(debit.getBalanceAfterTransaction()).isEqualTo(1_250L);
            assertThat(debit.getDepositAccount()).isNull();
            assertThat(debit.getCounterpartyName()).isNull();
            assertThat(credit.getWithdrawalAccount()).isNull();
            assertThat(credit.getBalanceAfterTransaction()).isNull();
            assertThat(credit.getDepositAccount()).isEqualTo(payout.getAccount());
            assertThat(accountApiFacade.cancel(payment.getId(), buyer).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        });
        assertThat(balance(payout)).isEqualTo(850L);
        assertThat(visibility.canViewBoard(post, buyer)).isTrue();
    }

    @Test
    void competingPostsCannotSpendTheSameBalanceTwice() throws Exception {
        Board secondPost = listing();
        Account shared = account(buyer, 1_000);
        List<Boolean> results = together(() -> tryPurchase(post, shared), () -> tryPurchase(secondPost, shared));
        assertThat(results).containsExactlyInAnyOrder(true, false);
        assertThat(balance(shared)).isEqualTo(250);
        assertThat(balance(payout)).isEqualTo(850);
        assertThat(ledger.findByAccount(shared, 0)).hasSize(1);
        assertThat(purchases.list(buyer, 0)).hasSize(1);
    }

    @Test
    void aFailureAfterPostingRollsBackBothBalancesLedgerAndEntitlement() {
        when(notifications.createNotification(any(), anyString(), eq(Group.TRAN), anyString()))
                .thenThrow(new IllegalStateException("fixture"));
        assertThatThrownBy(() -> payments.purchase(buyer, request)).hasMessage("fixture");
        assertNoCharge();
    }

    @Test
    void rejectsInvalidPriceInsufficientFundsImpersonationAndUnavailableAccounts() {
        assertThatThrownBy(() -> payments.purchase(buyer, new BoardPurchaseRequest(post.getId(), source.getAccount(), 1)))
                .isInstanceOf(BusinessStateException.class);
        assertThatThrownBy(() -> payments.purchase(seller, request)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> payments.purchase(member(), request)).isInstanceOf(IllegalArgumentException.class);
        Account low = account(buyer, 749L);
        assertThatThrownBy(() -> payments.purchase(buyer, new BoardPurchaseRequest(post.getId(), low.getAccount(), 750)))
                .isInstanceOf(BusinessStateException.class);
        Account savings = accounts.save(Account.builder().account(UUID.randomUUID().toString()).name("savings")
                .amount(5000).member(buyer).accountType(AccountType.TIME_DEPOSIT).build());
        assertThatThrownBy(() -> payments.purchase(buyer, new BoardPurchaseRequest(post.getId(), savings.getAccount(), 750)))
                .isInstanceOf(IllegalArgumentException.class);
        payout.setAccountStatus(AccountStatus.DELETED);
        accounts.save(payout);
        assertThatThrownBy(() -> payments.purchase(buyer, request)).isInstanceOf(BusinessStateException.class);
        assertNoCharge();
        verifyNoInteractions(notifications);
    }

    @Test
    void invisibleUnpublishedAndFreePostsCannotBePurchased() {
        boards.updateBoard(post.getId(), post.getContent(), CommonVisibility.PRIVATE);
        assertThatThrownBy(() -> payments.purchase(buyer, request)).isInstanceOf(ResponseStatusException.class);
        Board free = boards.save(Board.builder().member(seller).content("free").build());
        assertThatThrownBy(() -> payments.purchase(buyer, new BoardPurchaseRequest(free.getId(), source.getAccount(), 750)))
                .isInstanceOf(IllegalArgumentException.class);
        post.setPublication("TRASH");
        boards.save(post);
        assertThatThrownBy(() -> payments.purchase(buyer, request)).isInstanceOf(ResourceNotFoundException.class);
        assertNoCharge();
    }

    @Test
    void archiveShowsOnlyTheFirstFreePhotoAndHonorsVisibilityChanges() {
        Board free = boards.save(Board.builder().member(seller).content("free").build());
        images.save(BoardImg.builder().board(free).imgSrc("/images/first.jpg").build());
        images.save(BoardImg.builder().board(free).imgSrc("/images/second.jpg").build());
        bookmarks.save(buyer, free);

        assertThat(organizer.bookmarks(buyer)).singleElement().satisfies(saved -> {
            assertThat(saved.id()).isEqualTo(free.getId());
            assertThat(saved.thumbnailUrl()).isEqualTo("/images/first.jpg");
        });
        boards.updateBoard(free.getId(), free.getContent(), CommonVisibility.PRIVATE);
        assertThat(organizer.bookmarks(buyer)).isEmpty();
    }

    @Test
    void videoChecksPurchasesOnEachRequestAndSupportsSeeking() throws Exception {
        BoardImg video = images.save(BoardImg.builder().board(post).imgSrc(BoardImg.videoObjectKey("a.MP4", 100)).build());
        String path = "/api/boardImg/video/" + post.getId() + "/" + video.getId() + ".mp4";
        JwtManager login = mock(JwtManager.class);
        when(login.requireMember()).thenReturn(buyer);
        var mvc = MockMvcBuilders.standaloneSetup(new BoardImgApiController(photos, login)).build();
        mvc.perform(get(path).header("Range", "bytes=0-1")).andExpect(status().isNotFound());
        assertThat(details.find(post.getId(), buyer).orElseThrow().board().getImg()).isEmpty();
        payments.purchase(buyer, request);
        assertThat(details.find(post.getId(), buyer).orElseThrow().board().getImg())
                .extracting(BoardResponseDto.Photo::imgSrc).containsExactly(path);
        mvc.perform(head(path)).andExpect(status().isOk()).andExpect(header().string("Content-Length", "100"));
        mvc.perform(get(path).header("Range", "bytes=100-")).andExpect(status().is(416))
                .andExpect(header().string("Content-Range", "bytes */100"));
        verifyNoInteractions(storage);
        doAnswer(call -> {
            call.getArgument(3, java.io.OutputStream.class).write(new byte[]{3, 4});
            return null;
        }).when(storage).streamVideo(any(), eq(98L), eq(99L), any());
        var download = mvc.perform(get(path).header("Range", "bytes=-2"))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(download.getRequest().getAsyncContext().getTimeout()).isEqualTo(600_000L);
        mvc.perform(asyncDispatch(download)).andExpect(status().isPartialContent())
                .andExpect(header().string("Content-Range", "bytes 98-99/100"))
                .andExpect(header().string("Content-Type", "video/mp4"))
                .andExpect(content().bytes(new byte[]{3, 4}));
        doThrow(new java.io.IOException("storage unavailable"))
                .when(storage).streamVideo(any(), eq(0L), eq(1L), any());
        var failed = mvc.perform(get(path).header("Range", "bytes=0-1"))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(failed)).andExpect(status().isBadGateway())
                .andExpect(header().string("Content-Length", "0"))
                .andExpect(header().doesNotExist("Content-Range"));
        boards.updateBoard(post.getId(), post.getContent(), CommonVisibility.PRIVATE);
        mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test
    void onlyAuthorsCanPlayUnpublishedVideos() {
        follows.save(Follow.builder().follower(buyer).following(seller).build());
        for (String state : List.of("DRAFT", "SCHEDULED", "TRASH")) {
            Board item = Board.builder().member(seller).content("보관함").visibility(CommonVisibility.PUBLIC).build();
            item.setPublication(state);
            Board saved = boards.save(item);
            BoardImg video = images.save(BoardImg.builder().board(saved)
                    .imgSrc(BoardImg.videoObjectKey("camera.MOV", 200)).build());
            var metadata = photos.video(saved.getId(), video.getId(), "mov", seller, null, true);
            assertThat(metadata.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(metadata.getHeaders().getContentType().toString()).isEqualTo("video/quicktime");
            assertThatThrownBy(() -> photos.video(saved.getId(), video.getId(), "mov", buyer, null, false))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
        verifyNoInteractions(storage);
    }

    @Test
    void previewsSearchDiscussionAndPhotosRespectPurchaseAndVisibility() throws Exception {
        BoardImg image = images.save(BoardImg.builder().board(post).imgSrc(BoardImg.paidObjectKey("test.jpg")).build());
        Comment comment = comments.save(Comment.builder().member(seller).board(post).comments("comment" + seller.getId()).build());
        Reply reply = replies.save(Reply.builder().member(seller).comment(comment).reply("reply" + seller.getId()).build());
        bookmarks.save(buyer, post);
        BoardCursor cursor = BoardCursor.parse(0, 20, null);
        assertThat(visibility.canViewBoard(post, buyer)).isFalse();
        assertThat(visibility.canViewBoard(post, seller)).isTrue();
        assertThat(details.find(post.getId(), seller).orElseThrow().board().getContent()).isEqualTo(post.getContent());
        assertThat(boards.profileFeed(seller, buyer, false, cursor).boards()).singleElement().satisfies(this::assertLocked);
        assertThat(boards.searchFeed(buyer, post.getPreview(), false, 0, 10).boards()).singleElement().satisfies(this::assertLocked);
        assertLocked(details.find(post.getId(), buyer).orElseThrow().board());
        for (String secret : List.of(post.getContent(), comment.getComments(), reply.getReply())) {
            assertThat(boards.searchCards(buyer, secret, true, null, 0)).isEmpty();
            assertThat(boards.search(buyer, secret, true, 0, 10)).isEmpty();
        }
        assertThat(boards.searchCards(buyer, post.getPreview(), true, null, 0).get(0).hits())
                .extracting(BoardSearchHit::text).containsExactly("[유료] " + post.getPreview());
        BoardBookmarkDto preview = new BoardBookmarkDto(post.getId(), seller.getName(), "[유료] " + post.getPreview(), null);
        assertThat(boards.sharedPreviews(List.of(post.getId()), buyer)).containsExactly(preview);
        assertThat(bookmarks.list(buyer, 0)).containsExactly(preview);
        assertThat(organizer.bookmarks(buyer)).singleElement().satisfies(saved -> {
            assertThat(saved.text()).isEqualTo(preview.content());
            assertThat(saved.thumbnailUrl()).isNull();
        });
        assertThat(photos.paidPhoto(post.getId(), image.getId(), buyer).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verifyNoInteractions(storage);
        follows.save(Follow.builder().follower(buyer).following(seller).build());
        assertThat(boards.homeFeed(buyer, cursor).boards()).singleElement().satisfies(this::assertLocked);

        payments.purchase(buyer, request);
        BoardResponseDto unlocked = details.find(post.getId(), buyer).orElseThrow().board();
        assertThat(unlocked.isLocked()).isFalse();
        assertThat(unlocked.getContent()).isEqualTo(post.getContent());
        assertThat(unlocked.getImg()).extracting(BoardResponseDto.Photo::imgSrc)
                .containsExactly("/api/boardImg/paid/" + post.getId() + "/" + image.getId());
        assertThat(boards.homeFeed(buyer, cursor).boards().get(0).isLocked()).isFalse();
        assertThat(boards.searchCards(buyer, reply.getReply(), true, null, 0)).isNotEmpty();
        when(storage.readPaidPhoto(argThat(photo -> photo.getImgSrc().equals(image.getImgSrc())))).thenReturn(new byte[]{1, 2, 3});
        var photo = photos.paidPhoto(post.getId(), image.getId(), buyer);
        assertThat(photo.getHeaders().getCacheControl()).contains("no-store");
        var bytes = new java.io.ByteArrayOutputStream();
        photo.getBody().writeTo(bytes);
        assertThat(bytes.toByteArray()).containsExactly(1, 2, 3);
        assertThat(photos.paidPhoto(post.getId(), image.getId() + 1, buyer).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        boards.updateBoard(post.getId(), post.getContent(), CommonVisibility.PRIVATE);
        follows.deleteByFollowerAndFollowing(buyer, seller);
        assertThat(purchases.list(buyer, 0)).isEmpty();
        assertThat(photos.paidPhoto(post.getId(), image.getId(), buyer).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(visibility.canViewBoard(boards.findById(post.getId()), buyer)).isFalse();
    }

    private Map<?, ?> purchase(BoardPurchaseRequest input) {
        return (Map<?, ?>) payments.purchase(buyer, input).getBody();
    }

    private boolean tryPurchase(Board listing, Account debit) {
        try {
            purchase(new BoardPurchaseRequest(listing.getId(), debit.getAccount(), 750));
            return true;
        } catch (BusinessStateException lowBalance) {
            assertThat(lowBalance.getMessage()).contains("잔액이 부족");
            return false;
        }
    }

    private void assertLocked(BoardResponseDto dto) {
        assertThat(dto.isLocked()).isTrue();
        assertThat(dto.getPreview()).isEqualTo(post.getPreview());
        assertThat(dto.getContent()).isEmpty();
        assertThat(dto.getImg()).isEmpty();
    }

    private void assertNoCharge() {
        assertThat(balance(source)).isEqualTo(2_000L);
        assertThat(balance(payout)).isEqualTo(100L);
        assertThat(purchases.receipt(buyer, post.getId())).isEmpty();
        assertThat(ledger.findByAccount(source, 0)).isEmpty();
    }

    private Board listing() {
        Board board = Board.builder().member(seller).content("body" + UUID.randomUUID()).build();
        board.setPrice(750);
        board.setPayoutAccount(payout.getAccount());
        board.setPreview("preview" + UUID.randomUUID());
        return boards.save(board);
    }

    private Member member() {
        String key = UUID.randomUUID().toString();
        return members.save(Member.builder().email(key + "@example.test").name(key).phone(key)
                .birth("2000-01-01").role(Role.USER).profile("profile.png").pwd("unused").build());
    }

    private long balance(Account a) { return accounts.findById(a.getAccount()).orElseThrow().getAmount(); }

    private Account account(Member member, long balance) {
        return accounts.save(Account.builder().account("919" + Long.toUnsignedString(UUID.randomUUID().getLeastSignificantBits()))
                .amount(balance).member(member).name("test").accountType(AccountType.DEPOSIT_WITHDRAWAL).build());
    }
}
