package spring.study.board.facade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.account.component.TransactionAlerts;
import spring.study.account.dto.AccountTransactionResponseDto;
import spring.study.account.entity.*;
import spring.study.account.facade.AccountFacade;
import spring.study.account.repository.AccountRepository;
import spring.study.account.service.AccountService;
import spring.study.account.service.AccountTransactionService;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.component.BoardDetailReader;
import spring.study.board.component.BoardPublisher;
import spring.study.board.component.BoardPurchases;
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
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({BoardPaymentFacade.class, BoardPurchases.class, BoardService.class, VisibilityAccessPolicy.class,
        AccountService.class, AccountTransactionService.class, TransactionAlerts.class, AccountFacade.class,
        TransactionRunner.class, BoardDetailReader.class, CommentService.class, FavoriteService.class,
        BoardBookmarkService.class, BoardImgService.class, BoardImgFacade.class, BoardPublisher.class, PersonalOrganizer.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BoardPaymentPersistenceTest {
    @MockitoBean spring.study.payment.PaymentApproval approval;
    @Autowired MemberRepository members;
    @Autowired AccountRepository accounts;
    @Autowired AccountTransactionService ledger;
    @Autowired AccountFacade accountFacade;
    @Autowired BoardPaymentFacade payments;
    @Autowired BoardPurchases purchases;
    @Autowired BoardService boards;
    @Autowired BoardDetailReader details;
    @Autowired VisibilityAccessPolicy visibility;
    @Autowired BoardImgService images;
    @Autowired BoardImgFacade photos;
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
        var second = new BoardPurchaseRequest(post.getId(), other.getAccount(), 750L);
        var gate = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> payAtGate(gate, request));
            var b = pool.submit(() -> payAtGate(gate, second));
            var first = a.get(10, TimeUnit.SECONDS);
            var last = b.get(10, TimeUnit.SECONDS);
            assertThat(first.get("transactionId")).isEqualTo(last.get("transactionId"));
            assertThat(List.of(first.get("alreadyPurchased"), last.get("alreadyPurchased"))).containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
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
            var debit = new AccountTransactionResponseDto(payment, buyer);
            var credit = new AccountTransactionResponseDto(payment, seller);
            assertThat(debit.isCancelable()).isFalse();
            assertThat(debit.getBalanceAfterTransaction()).isEqualTo(1_250L);
            assertThat(debit.getDepositAccount()).isNull();
            assertThat(debit.getCounterpartyName()).isNull();
            assertThat(credit.getWithdrawalAccount()).isNull();
            assertThat(credit.getBalanceAfterTransaction()).isNull();
            assertThat(credit.getDepositAccount()).isEqualTo(payout.getAccount());
            assertThat(accountFacade.cancel(payment.getId(), buyer).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        });
        assertThat(balance(payout)).isEqualTo(850L);
        assertThat(visibility.canViewBoard(post, buyer)).isTrue();
    }

    @Test
    void competingPostsCannotSpendTheSameBalanceTwice() throws Exception {
        var secondPost = listing();
        var shared = account(buyer, 1_000);
        var gate = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var calls = List.of(post, secondPost).stream().map(board -> pool.submit(() -> {
                try {
                    payAtGate(gate, new BoardPurchaseRequest(board.getId(), shared.getAccount(), 750));
                    return true;
                } catch (BusinessStateException lowBalance) {
                    assertThat(lowBalance.getMessage()).contains("잔액이 부족");
                    return false;
                }
            })).toList();
            assertThat(List.of(calls.get(0).get(10, TimeUnit.SECONDS), calls.get(1).get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            pool.shutdownNow();
        }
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
        var low = account(buyer, 749L);
        assertThatThrownBy(() -> payments.purchase(buyer, new BoardPurchaseRequest(post.getId(), low.getAccount(), 750)))
                .isInstanceOf(BusinessStateException.class);
        var savings = accounts.save(Account.builder().account(UUID.randomUUID().toString()).name("savings")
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
        var free = boards.save(Board.builder().member(seller).content("free").build());
        assertThatThrownBy(() -> payments.purchase(buyer, new BoardPurchaseRequest(free.getId(), source.getAccount(), 750)))
                .isInstanceOf(IllegalArgumentException.class);
        post.setPublication("TRASH");
        boards.save(post);
        assertThatThrownBy(() -> payments.purchase(buyer, request)).isInstanceOf(ResourceNotFoundException.class);
        assertNoCharge();
    }

    @Test
    void archiveShowsOnlyTheFirstFreePhotoAndHonorsVisibilityChanges() {
        var free = boards.save(Board.builder().member(seller).content("free").build());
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
    void previewsSearchDiscussionAndPhotosRespectPurchaseAndVisibility() throws Exception {
        var image = images.save(BoardImg.builder().board(post).imgSrc(BoardImg.paidObjectKey("test.jpg")).build());
        var comment = comments.save(Comment.builder().member(seller).board(post).comments("comment" + seller.getId()).build());
        var reply = replies.save(Reply.builder().member(seller).comment(comment).reply("reply" + seller.getId()).build());
        bookmarks.save(buyer, post);
        var cursor = BoardCursor.parse(0, 20, null);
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
        var preview = new BoardBookmarkDto(post.getId(), seller.getName(), "[유료] " + post.getPreview(), null);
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
        var unlocked = details.find(post.getId(), buyer).orElseThrow().board();
        assertThat(unlocked.isLocked()).isFalse();
        assertThat(unlocked.getContent()).isEqualTo(post.getContent());
        assertThat(unlocked.getImg()).extracting(BoardResponseDto.Photo::imgSrc)
                .containsExactly("/api/boardImg/paid/" + post.getId() + "/" + image.getId());
        assertThat(boards.homeFeed(buyer, cursor).boards().get(0).isLocked()).isFalse();
        assertThat(boards.searchCards(buyer, reply.getReply(), true, null, 0)).isNotEmpty();
        when(storage.readPaidPhoto(argThat(photo -> photo.getImgSrc().equals(image.getImgSrc())))).thenReturn(new byte[]{1, 2, 3});
        var photo = photos.paidPhoto(post.getId(), image.getId(), buyer);
        assertThat(photo.getHeaders().getCacheControl()).contains("no-store");
        assertThat(photo.getBody()).containsExactly(1, 2, 3);
        assertThat(photos.paidPhoto(post.getId(), image.getId() + 1, buyer).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        boards.updateBoard(post.getId(), post.getContent(), CommonVisibility.PRIVATE);
        follows.deleteByFollowerAndFollowing(buyer, seller);
        assertThat(purchases.list(buyer, 0)).isEmpty();
        assertThat(photos.paidPhoto(post.getId(), image.getId(), buyer).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(visibility.canViewBoard(boards.findById(post.getId()), buyer)).isFalse();
    }

    private Map<?, ?> payAtGate(CyclicBarrier gate, BoardPurchaseRequest input) throws Exception {
        gate.await(5, TimeUnit.SECONDS);
        return (Map<?, ?>) payments.purchase(buyer, input).getBody();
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
        var board = Board.builder().member(seller).content("body" + UUID.randomUUID()).build();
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
