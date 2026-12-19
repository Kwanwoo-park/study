package spring.study.organizer;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import spring.study.account.entity.*;
import spring.study.admin.service.LedgerCheck;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.service.BoardService;
import spring.study.chat.client.ChatChanges;
import spring.study.chat.dto.ChatPollResponse;
import spring.study.chat.entity.*;
import spring.study.chat.facade.ChatSendFacade;
import spring.study.chat.service.*;
import spring.study.common.component.ModerationPolicy;
import spring.study.common.component.TransactionRunner;
import spring.study.common.time.ServiceTime;
import spring.study.kafka.component.MessageProducer;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.member.service.MemberService;
import spring.study.memo.dto.*;
import spring.study.memo.entity.MemoColor;
import spring.study.memo.service.MemoService;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Status;
import spring.study.notification.service.NotificationService;
import spring.study.organizer.facade.ReminderFacade;
import spring.study.organizer.facade.RoomPlannerFacade;
import spring.study.todo.entity.Todo;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({PersonalOrganizer.class, CalendarService.class, RoomPlanner.class, RoomPlannerFacade.class,
        ReminderFacade.class, MemoService.class, ChatRoomService.class, ChatRoomMemberService.class,
        ChatPollService.class, ChatPollVoteService.class, ChatMessageService.class, MemberService.class,
        ChatSendFacade.class, TransactionRunner.class, NotificationService.class, OrganizerJobs.class, LedgerCheck.class})
class OrganizerPersistenceTest {
    @Autowired EntityManager em;
    @Autowired MemoService memos;
    @Autowired PersonalOrganizer personal;
    @Autowired RoomPlannerFacade rooms;
    @Autowired ReminderFacade reminders;
    @Autowired CalendarService calendar;
    @Autowired NotificationService alerts;
    @Autowired MemberRepository members;
    @Autowired OrganizerJobs jobs;
    @Autowired LedgerCheck ledger;

    @Autowired ChatSendFacade sender;
    @MockitoBean ChatMessageImgService images;
    @MockitoBean ChatImageUploadService uploads;
    @MockitoBean ChatPresenceService presence;
    @MockitoBean ChatChanges changes;
    @MockitoBean ImageS3Service storage;
    @MockitoBean MessageProducer producer;
    @MockitoBean ModerationPolicy moderation;
    @MockitoBean BoardService boards;

    @Test
    void emptyLedgerIsConsistent() {
        ledger.check();
        assertThat(ledger.latest().count()).isZero();
        assertThat(ledger.latest().checked()).isZero();
    }

    @Test
    void ledgerNetsReversalsAndFeesAndNeverChangesBalances() {
        var owner = member("ledger");
        var debit = Account.builder().account("10101234").member(owner).name("출금")
                .accountType(AccountType.DEPOSIT_WITHDRAWAL).amount(998).build();
        var credit = Account.builder().account("20205678").member(owner).name("입금")
                .accountType(AccountType.DEPOSIT_WITHDRAWAL).amount(1).build();
        em.persist(debit);
        em.persist(credit);
        em.persist(AccountTransaction.builder().depositAccount(debit).amount(1000).transactionTime(ServiceTime.now())
                .transactionType(AccountTransactionType.DEPOSIT).transactionStatus(AccountTransactionStatus.COMPLETED).build());
        em.persist(AccountTransaction.builder().withdrawalAccount(debit).depositAccount(credit).amount(50).fee(2)
                .transactionType(AccountTransactionType.TRANSFER).transactionStatus(AccountTransactionStatus.CANCELED)
                .transactionTime(ServiceTime.now()).build());
        em.persist(AccountTransaction.builder().withdrawalAccount(credit).depositAccount(debit).amount(50)
                .transactionType(AccountTransactionType.CANCEL).transactionStatus(AccountTransactionStatus.COMPLETED)
                .transactionTime(ServiceTime.now()).build());
        em.flush();
        ledger.check();
        assertThat(ledger.latest().checked()).isEqualTo(2);
        assertThat(ledger.latest().differences()).singleElement().satisfies(row -> {
            assertThat(row.lastDigits()).isEqualTo("5678");
            assertThat(row.balance()).isOne();
            assertThat(row.ledger()).isZero();
        });
        em.clear();
        assertThat(em.find(Account.class, credit.getAccount()).getAmount()).isOne();
    }

    @Test
    void trashRestoresOneCopyAndNeverExposesOtherAccounts() {
        var me = member("memo-owner");
        var other = member("memo-other");
        var memo = memos.create(new MemoRequestDto("note", "body", MemoColor.MINT, true, null), me);
        memos.trash(MemoDraft.persisted(memo, me.getId()));
        em.flush();
        em.clear();
        assertThat(personal.summary(other).trash()).isEmpty();
        assertThat(personal.summary(me).trash()).singleElement().satisfies(item -> assertThat(item.excerpt()).isEqualTo("body"));
        personal.trash(me, memo.id(), true);
        assertThat(personal.summary(me).trash()).isEmpty();
        assertThat(memos.recent(me)).singleElement().satisfies(item -> assertThat(item.id()).isNotEqualTo(memo.id()));
        assertThat(personal.bookmarks(me)).isEmpty();
    }

    @Test
    void pushActionsAndCalendarRespectOwnership() {
        var me = member("tasks");
        var other = member("outsider");
        var task = Todo.builder().content("읽기").member(me).build();
        task.changeDueDate(ServiceTime.today());
        em.persist(task);
        var alert = alerts.createUngrouped(me, "테스트", Group.ADMIN, "/todo");
        alert.setTargetId(task.getId().toString());
        reminders.respond(me, alert.getId(), "HOUR");
        task = em.find(Todo.class, task.getId());
        assertThat(task.getRemindAt()).isAfter(ServiceTime.now());
        task.remindAt(ServiceTime.now().minusMinutes(1));
        jobs.reminders();
        assertThat(task.getRemindAt()).isNull();
        assertThat(calendar.month(me, YearMonth.from(ServiceTime.today()))).hasSize(1);
        assertThat(calendar.month(other, YearMonth.from(ServiceTime.today()))).isEmpty();
        assertThatThrownBy(() -> reminders.respond(other, alert.getId(), "DONE"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(task.isCompleted()).isFalse();
    }

    @Test
    void quietWindowCanCrossMidnightAndEndsExactlyOnTime() {
        var me = member("quiet");
        personal.quiet(me, new PersonalOrganizer.Quiet("22:00", "08:00"));
        assertThat(me.quietAt(LocalTime.MIDNIGHT)).isTrue();
        assertThat(me.quietAt(LocalTime.of(22, 0))).isTrue();
        assertThat(me.quietAt(LocalTime.of(8, 0))).isFalse();
    }

    @Test
    void roomPreferencesNoticesReservationsAndConfirmedMeetingsStayScoped() {
        var me = member("room");
        var room = ChatRoom.builder().roomId("r").name("모임").count(1L).build();
        em.persist(room);
        em.persist(ChatRoomMember.builder().member(me).room(room).build());
        em.persist(ChatMessage.builder().id("test").room(room).member(me).type(MessageType.TALK).message("모여요").build());
        rooms.settings(me, "r", new RoomPlanner.Settings("PINNED", true));
        rooms.notice(me, "r", "test");
        var choice = new ChatPoll(room, "언제", LocalDateTime.now().minusHours(1), List.of("아침", "저녁"));
        choice.createdBy(me.getId());
        em.persist(choice);
        em.persist(new ChatPollVote(choice, me, 1));
        em.flush();
        em.clear();
        assertThat(rooms.list(me)).singleElement().satisfies(row -> {
            assertThat(row.placement()).isEqualTo("PINNED");
            assertThat(row.notice()).isEqualTo("모여요");
            assertThat(row.bypassQuiet()).isTrue();
        });
        var detail = rooms.detail(me, "r");
        assertThat(detail.get("canConfirm")).isEqualTo(List.of(choice.getId()));
        assertThat((List<?>) detail.get("polls")).singleElement().isInstanceOfSatisfying(ChatPollResponse.class, poll -> {
            assertThat(poll.counts()).containsExactly(0L, 1L);
            assertThat(poll.myChoice()).isEqualTo(1);
        });
        var time = ServiceTime.now().plusDays(1);
        rooms.confirm(me, "r", new RoomPlanner.Meeting(choice.getId(), 1, time));
        assertThat(calendar.month(me, YearMonth.from(time))).singleElement().satisfies(entry -> assertThat(entry.title()).contains("저녁"));
        rooms.schedule(me, "r", new RoomPlanner.Schedule("안녕하세요", time));
        var pending = personal.summary(me).pending();
        assertThat(pending).hasSize(1);
        personal.cancel(me, pending.get(0).id());
        assertThat(personal.summary(me).pending()).isEmpty();
        sender.inviteToRooftop(me, "r");
        verify(producer).sendMessage(argThat(message ->
                message.getMessage().equals("옥상 놀이터에 초대합니다.\n/playground")
                        && message.getEmail().equals(me.getEmail()) && message.getRoomId().equals("r")));
        assertThatThrownBy(() -> sender.inviteToRooftop(member("outsider"), "r"))
                .isInstanceOf(ResponseStatusException.class);
        verify(producer, times(1)).sendMessage(any());
        assertThatThrownBy(() -> rooms.settings(member("other"), "r", new RoomPlanner.Settings("NORMAL", null)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void chatReplyUsesTheAlertRoomAndMarksItReadOnlyAfterSending() {
        var me = member("replier");
        var room = ChatRoom.builder().roomId("reply-room").name("모임").count(1L).build();
        em.persist(room);
        em.persist(ChatRoomMember.builder().member(me).room(room).build());
        var alert = alerts.createUngrouped(me, "새 메시지", Group.CHAT, room.getRoomId());
        String key = UUID.randomUUID().toString();

        sender.replyToNotification(me, alert.getId(), key, "네");
        em.flush();
        em.clear();
        assertThat(em.find(ChatMessage.class, key).getRoom().getRoomId()).isEqualTo("reply-room");
        assertThat(alerts.findById(alert.getId()).getReadStatus()).isEqualTo(Status.READ);
        verify(producer).sendMessage(argThat(message -> message.getId().equals(key) && message.getMessage().equals("네")));

        assertThatThrownBy(() -> sender.replyToNotification(me, alert.getId(), key, "중복"))
                .isInstanceOf(ResponseStatusException.class);
        verify(producer, times(1)).sendMessage(any());
    }

    @Test
    void failedReplyDoesNotConsumeTheAlert() {
        var me = member("leftChat");
        var alert = alerts.createUngrouped(me, "새 메시지", Group.CHAT, "deleted-room");
        assertThatThrownBy(() -> sender.replyToNotification(me, alert.getId(), UUID.randomUUID().toString(), "네"))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(alerts.findById(alert.getId()).getReadStatus()).isEqualTo(Status.UNREAD);
        verify(producer, never()).sendMessage(any());
    }

    private Member member(String name) {
        String phone = "010" + String.format("%08d", Integer.toUnsignedLong(name.hashCode()) % 100000000);
        return members.saveAndFlush(Member.builder().email(name + "@example.test").name(name).pwd("test-hash")
                .phone(phone).birth("2000-01-01").profile("profile.png").role(Role.USER).build());
    }
}
