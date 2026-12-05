package spring.study.comment.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.comment.entity.Comment;
import spring.study.comment.facade.CommentFacade;
import spring.study.comment.service.CommentService;
import spring.study.common.facade.CommonFacade;
import spring.study.common.facade.ModerationFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.notification.service.NotificationService;
import spring.study.reply.entity.Reply;
import spring.study.reply.service.ReplyService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false"}, showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({CommentFacade.class, CommentService.class, BoardService.class, ReplyService.class, VisibilityAccessPolicy.class})
class CommentListPersistenceTest {
    @Autowired private TestEntityManager entityManager;
    @Autowired private CommentFacade comments;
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
        when(jwtManager.getLoginMember(any())).thenReturn(author);
        var mvc = MockMvcBuilders.standaloneSetup(new CommentApiController(
                jwtManager, new CommonFacade(), comments, mock(ModerationFacade.class))).build();

        mvc.perform(get("/api/comment/list").param("id", board.getId().toString()).param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.nextCursor").value(2))
                .andExpect(jsonPath("$.list[0].id").value(latest.getId().intValue()))
                .andExpect(jsonPath("$.list[0].member.name").value("작성자"))
                .andExpect(jsonPath("$.list[0].replyCount").value(2))
                .andExpect(jsonPath("$.list[1].id").value(withoutReplies.getId().intValue()))
                .andExpect(jsonPath("$.list[1].replyCount").value(0));
        mvc.perform(get("/api/comment/list").param("id", board.getId().toString()).param("limit", "2").param("cursor", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextCursor").value(0))
                .andExpect(jsonPath("$.list[0].id").value(oldest.getId().intValue()))
                .andExpect(jsonPath("$.list[0].replyCount").value(0));
    }
}
