package spring.study.board.facade;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.controller.BoardApiController;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.dto.BoardSearchCard;
import spring.study.comment.entity.Comment;
import spring.study.reply.entity.Reply;
import spring.study.comment.repository.CommentRepository;
import spring.study.reply.repository.ReplyRepository;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardBookmark;
import spring.study.board.entity.BoardImg;
import spring.study.board.repository.BoardRepository;
import spring.study.board.repository.BoardBookmarkRepository;
import spring.study.board.service.BoardImgService;
import spring.study.board.service.BoardService;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.component.TransactionRunner;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.facade.CommonFacade;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({BoardService.class, BoardImgService.class, TransactionRunner.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BoardWritePersistenceTest {
    @Autowired BoardRepository boards;
    @Autowired CommentRepository comments;
    @Autowired ReplyRepository replies;
    @Autowired BoardBookmarkRepository bookmarks;
    @Autowired MemberRepository members;
    @Autowired BoardService boardService;
    @Autowired BoardImgService boardImgs;
    @Autowired TransactionRunner transactions;
    private ImageS3Service storage;
    private Member member;

    @BeforeEach
    void setUp() {
        String unique = UUID.randomUUID().toString();
        member = members.save(Member.builder().email(unique + "@example.test").name("작성자").pwd("test")
                .phone(unique).birth("2000-01-01").profile("profile.png").role(Role.USER).build());
        storage = mock(ImageS3Service.class, CALLS_REAL_METHODS);
        doNothing().when(storage).deleteImage(anyString());
    }

    @Test
    void rejectsTextOnlyRequestsAndNonPhotoAttachmentsWithoutStoringAPost() throws Exception {
        long before = boards.count();
        MockMvc mvc = mvc(boardImgs);

        mvc.perform(post("/api/board/write").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"본문\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/board/write").param("content", "본문"))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/board/write").file(new MockMultipartFile("file", "empty.png", "image/png", new byte[0]))
                        .param("content", "본문"))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/board/write").file(new MockMultipartFile("file", "text.png", "image/png", new byte[]{1, 2, 3}))
                        .param("content", "본문"))
                .andExpect(status().isBadRequest());

        assertThat(boards.count()).isEqualTo(before);
        verify(storage, never()).uploadImageToS3(any(), anyString());
    }

    @Test
    void commitsThePostAndPhotosTogether() throws Exception {
        doAnswer(call -> "https://example.test/" + call.getArgument(1, String.class))
                .when(storage).uploadImageToS3(any(), anyString());

        mvc(boardImgs).perform(multipart("/api/board/write").file(photo("first.png")).file(photo("second.png"))
                        .param("content", "사진 게시글").param("visibility", "PRIVATE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").isNumber());

        assertThat(boardService.findByMember(member)).singleElement().satisfies(board -> {
            assertThat(board.getContent()).isEqualTo("사진 게시글");
            assertThat(board.getVisibility()).isEqualTo(CommonVisibility.PRIVATE);
            assertThat(board.getImg()).extracting(BoardImg::getImgSrc).hasSize(2).allSatisfy(url ->
                    assertThat(url).startsWith("https://example.test/board-"));
        });
    }

    @Test
    void repeatedPublishReturnsOriginalPostWithoutUploadingAgain() throws Exception {
        doAnswer(call -> "https://example.test/" + call.getArgument(1, String.class))
                .when(storage).uploadImageToS3(any(), anyString());
        MockMvc mvc = mvc(boardImgs);
        String requestId = UUID.randomUUID().toString();

        String first = mvc.perform(multipart("/api/board/write").file(photo("first.png"))
                        .param("content", "본문").param("publishId", requestId))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(multipart("/api/board/write").file(photo("again.png"))
                        .param("content", "본문").param("publishId", requestId))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(first));

        assertThat(boardService.findByMember(member)).hasSize(1);
        verify(storage).uploadImageToS3(any(), anyString());
    }

    @Test
    void searchesVisiblePostsAcrossKeyboardLayoutsAndFiltersBookmarks() {
        String unique = UUID.randomUUID().toString();
        Member outsider = members.save(Member.builder().email(unique + "@example.test").name("다른 회원").pwd("test")
                .phone(unique).birth("2000-01-01").profile("profile.png").role(Role.USER).build());
        String suffix = Integer.toUnsignedString(unique.hashCode());
        String text = "안녕 " + suffix;
        Board saved = boards.save(Board.builder().content(text).member(outsider).build());
        Board privateBoard = boards.save(Board.builder().content(text).member(outsider).visibility(CommonVisibility.PRIVATE).build());
        Board own = boards.save(Board.builder().content(text).member(member).visibility(CommonVisibility.PRIVATE).build());
        bookmarks.save(new BoardBookmark(member, saved));
        bookmarks.save(new BoardBookmark(member, privateBoard));

        assertThat(boardService.search(member, "dkssud " + suffix, false, 0, 20))
                .extracting(Board::getId).containsExactlyInAnyOrder(saved.getId(), own.getId());
        assertThat(boardService.search(member, "dkssud " + suffix, true, 0, 20))
                .extracting(Board::getId).containsExactly(saved.getId());
    }

    @Test
    void matchesAreGroupedWithoutLeakingPrivateDiscussionsOrDuplicatingPosts() {
        String key = "검색" + Integer.toUnsignedString(UUID.randomUUID().hashCode());
        Member author = members.save(Member.builder().email(key + "@example.test").name(key).pwd("test")
                .phone(key).birth("2000-01-01").profile("profile.png").role(Role.USER).build());
        Board visible = boards.save(Board.builder().member(author).content("다른 본문").build());
        Board hidden = boards.save(Board.builder().member(author).content(key).visibility(CommonVisibility.PRIVATE).build());
        Board bodyHit = boards.save(Board.builder().member(member).content(key).build());
        for (Board board : java.util.List.of(visible, hidden)) {
            Comment comment = comments.save(Comment.builder().board(board).member(member).comments(key + " 댓글").build());
            replies.save(Reply.builder().comment(comment).member(author).reply(key + " 답글").build());
        }
        bookmarks.save(new BoardBookmark(member, hidden));
        bookmarks.save(new BoardBookmark(member, visible));
        var groups = boardService.searchCards(member, key, false, null, 0);
        assertThat(groups).extracting(BoardSearchCard::group).containsExactly(BoardSearchGroup.values());
        for (var card : groups) {
            assertThat(card.hits().getContent()).singleElement().satisfies(hit ->
                    assertThat(hit.boardId()).isEqualTo(card.group() == BoardSearchGroup.CONTENT ? bodyHit.getId() : visible.getId()));
        }
        assertThat(boardService.searchCards(member, key, true, null, 0)).extracting(BoardSearchCard::group)
                .containsExactly(BoardSearchGroup.AUTHOR, BoardSearchGroup.COMMENT, BoardSearchGroup.REPLY);
        assertThat(boardService.search(member, key, false, 0, 10)).extracting(Board::getId)
                .containsExactlyInAnyOrder(visible.getId(), bodyHit.getId());
        assertThat(boardService.searchCards(member, "", true, null, 0)).extracting(BoardSearchCard::group)
                .containsExactly(BoardSearchGroup.CONTENT);
    }

    @Test
    void failedUploadOrFailedPhotoInsertLeavesNoPostAndCleansUpUploads() throws Exception {
        long before = boards.count();
        doAnswer(call -> "https://example.test/" + call.getArgument(1, String.class))
                .when(storage).uploadImageToS3(any(), anyString());
        doThrow(new IOException("fixture upload failure"))
                .when(storage).uploadImageToS3(org.mockito.ArgumentMatchers.argThat(file -> "failed.png".equals(file.getOriginalFilename())), anyString());

        mvc(boardImgs).perform(multipart("/api/board/write").file(photo("first.png")).file(photo("failed.png"))
                        .param("content", "본문"))
                .andExpect(status().isInternalServerError());
        assertThat(boards.count()).isEqualTo(before);
        verify(storage, times(2)).deleteImage(anyString());

        BoardImgService failingImages = mock(BoardImgService.class);
        doThrow(new DataIntegrityViolationException("fixture photo persistence failure")).when(failingImages).saveAll(anyList());
        mvc(failingImages).perform(multipart("/api/board/write").file(photo("first.png")).param("content", "본문"))
                .andExpect(status().isInternalServerError());
        assertThat(boards.count()).isEqualTo(before);
        verify(storage, times(3)).deleteImage(anyString());
    }

    private MockMvc mvc(BoardImgService imageService) {
        var facade = new BoardFacade(null, boardService, null, null, null,
                imageService, null, storage, null, null, transactions);
        JwtManager jwt = mock(JwtManager.class);
        when(jwt.getLoginMember(any())).thenReturn(member);
        var controller = new BoardApiController(facade, jwt, mock(CommonFacade.class), mock(ModerationFacade.class), null);
        return MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private MockMultipartFile photo(String filename) throws IOException {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return new MockMultipartFile("file", filename, "image/png", bytes.toByteArray());
    }
}
