package spring.study.comment.controller;

import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.H2JpaTest;
import spring.study.board.component.BoardPurchases;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.service.BoardService;
import spring.study.comment.entity.Comment;
import spring.study.comment.facade.CommentApiFacade;
import spring.study.comment.service.CommentService;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.notification.service.NotificationService;
import spring.study.reply.controller.ReplyApiController;
import spring.study.reply.entity.Reply;
import spring.study.reply.facade.ReplyApiFacade;
import spring.study.reply.service.ReplyService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@H2JpaTest
@TestPropertySource(properties = {"spring.jpa.open-in-view=false"})
@Import({CommentApiFacade.class, CommentService.class, BoardService.class, BoardPurchases.class,
        ReplyApiFacade.class, ReplyService.class, VisibilityAccessPolicy.class})
class CommentListPersistenceTest {
    @Autowired private TestEntityManager entityManager;
    @Autowired private CommentApiFacade comments;
    @Autowired private ReplyApiFacade replies;
    @MockitoBean private NotificationService notifications;

    @Test
    void commentListSerializesReplyCountsWithoutAnOpenRequestSession() throws Exception {
        Member author = entityManager.persist(Member.builder().email("author@example.test").name("작성자")
                .pwd("unused").phone("01011112222").birth("2000-01-01").profile("/img/profile.png").role(Role.USER).build());
        Board board = entityManager.persist(Board.builder().content("게시글").member(author).build());
        Comment oldest = entityManager.persist(Comment.builder().board(board).member(author).comments("첫 댓글").build());
        Comment withoutReplies = entityManager.persist(Comment.builder().board(board).member(author).comments("답글 없음").build());
        Comment latest = entityManager.persist(Comment.builder().board(board).member(author).comments("최근 댓글").build());
        entityManager.persist(Reply.builder().comment(latest).member(author).reply("첫 답글").build());
        entityManager.persist(Reply.builder().comment(latest).member(author).reply("둘째 답글").build());
        TestTransaction.flagForCommit();
        TestTransaction.end();

        JwtManager jwtManager = mock(JwtManager.class);
        when(jwtManager.requireMember()).thenReturn(author);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new CommentApiController(
                jwtManager, comments, mock(ModerationFacade.class))).build();

        mvc.perform(get("/api/comment/list").param("id", board.getId().toString()).param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.nextCursor").value(2))
                .andExpect(jsonPath("$.list[0].id").value(latest.getId().intValue()))
                .andExpect(jsonPath("$.list[0].member").value(aMapWithSize(4)))
                .andExpect(jsonPath("$.list[0].member.id").value(author.getId().intValue()))
                .andExpect(jsonPath("$.list[0].member.email").value(author.getEmail()))
                .andExpect(jsonPath("$.list[0].member.name").value("작성자"))
                .andExpect(jsonPath("$.list[0].member.profile").value(author.getProfile()))
                .andExpect(jsonPath("$.list[0].replyCount").value(2))
                .andExpect(jsonPath("$.list[1].id").value(withoutReplies.getId().intValue()))
                .andExpect(jsonPath("$.list[1].replyCount").value(0));
        mvc.perform(get("/api/comment/list").param("id", board.getId().toString()).param("limit", "2").param("cursor", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextCursor").value(0))
                .andExpect(jsonPath("$.list[0].id").value(oldest.getId().intValue()))
                .andExpect(jsonPath("$.list[0].replyCount").value(0));
    }

    @Test
    void replyPageLoadsAuthorsInOneProjectionAndSkipsPhotosAndAnUnnecessaryCount() throws Exception {
        Member owner = member("owner", "post-owner");
        Member commenter = member("commenter", "comment-owner");
        Board board = entityManager.persist(Board.builder().content("게시글").member(owner).build());
        entityManager.persist(BoardImg.builder().board(board).imgSrc("/img/post.jpg").build());
        Comment comment = entityManager.persist(Comment.builder().board(board).member(commenter).comments("댓글").build());
        for (int i = 1; i <= 3; i++) {
            Member writer = member("writer" + i, "writer-" + i);
            entityManager.persist(Reply.builder().comment(comment).member(writer).reply("답글 " + i).build());
        }
        entityManager.flush();
        entityManager.clear();

        JwtManager jwtManager = mock(JwtManager.class);
        when(jwtManager.requireMember()).thenReturn(owner);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ReplyApiController(
                jwtManager, replies, mock(ModerationFacade.class))).build();
        Statistics stats = entityManager.getEntityManager().unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long before = stats.getPrepareStatementCount();
            mvc.perform(get("/api/reply/list").param("id", comment.getId().toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.nextCursor").value(0))
                    .andExpect(jsonPath("$.list[0].member").value(aMapWithSize(4)))
                    .andExpect(jsonPath("$.list[0].member.name").value("writer1"))
                    .andExpect(jsonPath("$.list[0].member.email").value("writer1@example.test"))
                    .andExpect(jsonPath("$.list[0].member.profile").value(Member.DEFAULT_PROFILE))
                    .andExpect(jsonPath("$.list[0].commentMember").value(aMapWithSize(4)))
                    .andExpect(jsonPath("$.list[0].commentMember.email").value(commenter.getEmail()))
                    .andExpect(jsonPath("$.list[2].reply").value("답글 3"));
            // One access check for the public post and one page query, independent of author count.
            assertThat(stats.getPrepareStatementCount() - before).isEqualTo(2);
        } finally {
            stats.setStatisticsEnabled(enabled);
        }
    }

    private Member member(String name, String phone) {
        return entityManager.persist(Member.builder().email(name + "@example.test").name(name)
                .pwd("unused").phone(phone).birth("2000-01-01")
                .profile("KakaoTalk_Photo_2023-04-14-21-36-15.jpeg").role(Role.USER).build());
    }
}
