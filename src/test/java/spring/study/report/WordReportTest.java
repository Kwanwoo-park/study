package spring.study.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.H2JpaTest;
import spring.study.board.service.BoardService;
import spring.study.chat.service.ChatMessageService;
import spring.study.comment.service.CommentService;
import spring.study.common.service.JwtManager;
import spring.study.forbidden.controller.ForbiddenApiController;
import spring.study.forbidden.dto.ForbiddenRequestDto;
import spring.study.forbidden.entity.Forbidden;
import spring.study.forbidden.entity.Risk;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.report.dto.ReportProcessRequestDto;
import spring.study.report.dto.ReportRequestDto;
import spring.study.report.dto.ReportResponseDto;
import spring.study.report.entity.Report;
import spring.study.report.entity.ReportAction;
import spring.study.report.entity.ReportReason;
import spring.study.report.entity.ReportStatus;
import spring.study.report.entity.ReportTargetType;
import spring.study.report.facade.ReportApiFacade;
import spring.study.report.service.ReportService;
import spring.study.sanction.service.MemberSanctionService;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@H2JpaTest
@Import({ReportApiFacade.class, ReportService.class, ForbiddenService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WordReportTest {
    @Autowired ReportApiFacade facade;
    @Autowired ReportService reports;
    @Autowired ForbiddenService dictionary;
    @Autowired MemberRepository members;
    @MockitoBean MemberService memberService;
    @MockitoBean BoardService boards;
    @MockitoBean CommentService comments;
    @MockitoBean ChatMessageService messages;
    @MockitoBean spring.study.board.component.BoardCleanup cleanup;
    @MockitoBean spring.study.reply.service.ReplyService replies;
    @MockitoBean spring.study.chat.component.ChatMessageUpdates updates;
    @MockitoBean MemberSanctionService sanctions;
    @MockitoBean NotificationService notifications;

    private final Member admin = Member.builder().role(Role.ADMIN).name("관리자").build();

    @Test
    void contentDecisionDeletesOnlyTheReportedTargetAndRollsBackOnFailure() {
        Member user = member("content");
        var post = spring.study.board.entity.Board.builder().id(11L).build();
        var comment = new spring.study.comment.entity.Comment();
        comment.setId(22L);
        var message = new spring.study.chat.entity.ChatMessage();
        when(boards.findById(11L)).thenReturn(post);
        when(comments.findById(22L)).thenReturn(comment);
        when(messages.findById("message-3")).thenReturn(message);
        long postId = report(user, ReportTargetType.BOARD, "11");
        long commentId = report(user, ReportTargetType.COMMENT, "22");
        long chatId = report(user, ReportTargetType.CHAT_MESSAGE, "message-3");
        long memberId = report(user, ReportTargetType.MEMBER, "44");

        assertThat(reports.findById(memberId).isContentDeletionSupported()).isFalse();
        fails(HttpStatus.BAD_REQUEST, () -> decide(memberId, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null));
        fails(HttpStatus.BAD_REQUEST, () -> decide(postId, ReportStatus.REVIEWING, ReportAction.CONTENT_DELETE, null));
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT)).doNothing().when(boards).deletePermanently(post);
        fails(HttpStatus.CONFLICT, () -> decide(postId, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null));
        assertThat(reports.findById(postId).getStatus()).isEqualTo(ReportStatus.PENDING);
        assertThat(reports.findById(postId).isContentDeletionSupported()).isTrue();
        decide(postId, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null);
        assertThat(reports.findById(postId).getStatus()).isEqualTo(ReportStatus.RESOLVED);
        verify(cleanup, times(2)).removeDependencies(post);
        decide(commentId, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null);
        verify(replies).deleteByComments(List.of(comment));
        verify(comments).deleteById(22L);
        decide(chatId, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null);
        fails(HttpStatus.CONFLICT, () -> decide(chatId, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null));
        verify(updates).deleteForAll(message, admin);
    }

    @Test
    void missingTemplateVersionKeepsTheReportOpen() {
        long id = report(member("template"), ReportTargetType.TEMPLATE, "95:old-version");
        fails(HttpStatus.CONFLICT, () -> decide(id, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null));
        assertThat(reports.findById(id).getStatus()).isEqualTo(ReportStatus.PENDING);
    }

    private long report(Member user, ReportTargetType type, String target) {
        var dto = request(target);
        dto.setTargetType(type);
        return reports.create(dto, user).getId();
    }

    @Test
    void approvalRegistersOnlyTheReviewedWordAndDoesNotSanctionAnyone() {
        Member user = member("applicant");
        when(memberService.findAdministrators()).thenReturn(List.of(admin));
        long id = submit(user, "  예시단어  ");
        verify(notifications).createNotification(eq(admin), contains("금칙어 신청"), eq(Group.ADMIN),
                eq("/admin/report?reportId=" + id));
        assertThat(reports.findByReporter(user, 0, 20).getContent()).singleElement().satisfies(row -> {
            assertThat(row.getTargetType()).isEqualTo(ReportTargetType.FORBIDDEN_WORD);
            assertThat(row.getTargetId()).isEqualTo("예시단어");
            assertThat(row.getStatus()).isEqualTo(ReportStatus.PENDING);
        });
        decide(id, ReportStatus.REVIEWING, ReportAction.NONE, null);
        assertThat(dictionary.findWordList(Status.APPROVAL, "예시단어")).isZero();
        fails(HttpStatus.CONFLICT, () -> submit(member("duplicate"), "예시단어"));
        fails(HttpStatus.CONFLICT, () -> facade.cancel(id, user));
        decide(id, ReportStatus.RESOLVED, ReportAction.REGISTER_WORD, Risk.MIDDLE);
        assertThat(dictionary.findWordList(Status.APPROVAL, "예시단어")).isEqualTo(2);
        assertThat(reports.findById(id).getAction()).isEqualTo(ReportAction.REGISTER_WORD);
        fails(HttpStatus.CONFLICT, () -> submit(user, "예시단어"));
        fails(HttpStatus.CONFLICT, () -> decide(id, ReportStatus.RESOLVED, ReportAction.REGISTER_WORD, Risk.HIGH));
        verifyNoInteractions(sanctions, boards, comments, messages);
    }

    @Test
    void onlyOwnPendingRequestCanBeCancelledAndClosedRequestsFreeTheWord() {
        Member user = member("cancel");
        Member other = member("other");
        long id = submit(user, "재신청");
        fails(HttpStatus.FORBIDDEN, () -> facade.cancel(id, other));
        fails(HttpStatus.CONFLICT, () -> submit(other, " 재신청"));
        facade.cancel(id, user);
        long reopened = submit(user, "재신청");
        decide(reopened, ReportStatus.REJECTED, ReportAction.NONE, null);
        assertThat(submit(user, "재신청")).isGreaterThan(reopened);
        assertThat(reports.findById(id).getStatus()).isEqualTo(ReportStatus.CANCELED);
        assertThat(reports.findById(reopened).getStatus()).isEqualTo(ReportStatus.REJECTED);
        assertThat(dictionary.findWordList(Status.APPROVAL, "재신청")).isZero();
    }

    @Test
    void inappropriateActionsNeverChangeTheReportOrModerationState() {
        Member user = member("validation");
        long id = submit(user, "잘못된조치");
        fails(HttpStatus.BAD_REQUEST, () -> decide(id, ReportStatus.RESOLVED, ReportAction.WARNING, null));
        fails(HttpStatus.BAD_REQUEST, () -> decide(id, ReportStatus.RESOLVED, ReportAction.CONTENT_DELETE, null));
        fails(HttpStatus.BAD_REQUEST, () -> decide(id, ReportStatus.RESOLVED, ReportAction.REGISTER_WORD, null));
        fails(HttpStatus.BAD_REQUEST, () -> decide(id, ReportStatus.REJECTED, ReportAction.REGISTER_WORD, Risk.HIGH));
        fails(HttpStatus.BAD_REQUEST, () -> decide(id, ReportStatus.REVIEWING, ReportAction.NONE, Risk.LOW));
        assertThat(reports.findById(id).getStatus()).isEqualTo(ReportStatus.PENDING);
        assertThat(dictionary.findWordList(Status.APPROVAL, "잘못된조치")).isZero();
        ReportRequestDto ordinary = request("99");
        ordinary.setTargetType(ReportTargetType.BOARD);
        Report board = reports.create(ordinary, user);
        fails(HttpStatus.BAD_REQUEST, () -> decide(board.getId(), ReportStatus.RESOLVED, ReportAction.REGISTER_WORD, Risk.HIGH));
        verifyNoInteractions(sanctions);
    }

    @Test
    void registrationFailureRollsBackTheReportDecision() {
        long id = submit(member("rollback"), "선등록");
        dictionary.register("선등록", Risk.LOW);
        fails(HttpStatus.CONFLICT, () -> decide(id, ReportStatus.RESOLVED, ReportAction.REGISTER_WORD, Risk.HIGH));
        assertThat(reports.findById(id).getStatus()).isEqualTo(ReportStatus.PENDING);
        assertThat(dictionary.findWordList(Status.APPROVAL, "선등록")).isEqualTo(1);
    }

    @Test
    void legacyFormUsesTheReportQueueAndCannotApproveOrChooseRisk() {
        JwtManager jwt = mock(JwtManager.class);
        Member user = member("legacy");
        when(jwt.requireMember()).thenReturn(user);
        ForbiddenApiController old = new ForbiddenApiController(jwt, facade);
        old.forbiddenWordApply(ForbiddenRequestDto.builder().word("구형앱").risk(Risk.HIGH).status(Status.APPROVAL).build());
        assertThat(reports.findByReporter(user, 0, 20).getContent()).singleElement()
                .extracting(ReportResponseDto::getTargetId).isEqualTo("구형앱");
        assertThat(dictionary.findByWord("구형앱")).isEmpty();
        Forbidden previous = dictionary.save(Forbidden.builder().word("이전신청").risk(Risk.LOW).status(Status.PROPOSAL).build());
        fails(HttpStatus.CONFLICT, () -> submit(user, "이전신청"));
        dictionary.updateStatus(Status.APPROVAL, List.of(previous.getId()));
        assertThat(dictionary.findWordList(Status.APPROVAL, "이전신청")).isEqualTo(1);
        assertThat(dictionary.updateStatus(Status.EXAMINE, List.of(previous.getId()))).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "줄\n바꿈", "탭\t문자"})
    void invalidWordsAreRejectedEvenForOldClients(String word) {
        fails(HttpStatus.BAD_REQUEST, () -> facade.create(request(word), admin));
    }

    private Member member(String name) {
        return members.save(Member.builder().role(Role.USER).email(name + "@example.test").name(name)
                .pwd("test").phone(name).birth("2000-01-01").profile("p").build());
    }

    private ReportRequestDto request(String word) {
        ReportRequestDto dto = new ReportRequestDto();
        dto.setTargetType(ReportTargetType.FORBIDDEN_WORD);
        dto.setTargetId(word);
        dto.setReason(ReportReason.ABUSE);
        dto.setDescription("사용 사례");
        return dto;
    }

    private long submit(Member member, String word) {
        return (Long) ((Map<?, ?>) facade.create(request(word), member).getBody()).get("result");
    }

    private void decide(long id, ReportStatus status, ReportAction action, Risk risk) {
        ReportProcessRequestDto dto = new ReportProcessRequestDto();
        dto.setStatus(status);
        dto.setAction(action);
        dto.setRisk(risk);
        facade.process(id, dto, admin);
    }

    private static void fails(HttpStatus status, Runnable operation) {
        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(operation::run)
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(status));
    }
}
