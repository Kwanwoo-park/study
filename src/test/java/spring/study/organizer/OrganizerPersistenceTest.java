package spring.study.organizer;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.entity.*;
import spring.study.account.entity.*;
import spring.study.chat.facade.ChatPollFacade;
import spring.study.chat.facade.ChatSendFacade;
import spring.study.chat.service.*;
import spring.study.common.component.TransactionRunner;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.memo.dto.*;
import spring.study.memo.service.MemoService;
import spring.study.memo.entity.MemoColor;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.todo.entity.Todo;

import java.time.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({PersonalOrganizer.class, CalendarService.class, RoomPlanner.class, MemoService.class,
        ChatRoomService.class, ChatRoomMemberService.class, ChatPollService.class, ChatPollVoteService.class,
        ChatPollFacade.class, TransactionRunner.class, NotificationService.class, OrganizerJobs.class, spring.study.admin.service.LedgerCheck.class})
class OrganizerPersistenceTest {
    @Autowired EntityManager em;
    @Autowired MemoService memos;
    @Autowired PersonalOrganizer personal;
    @Autowired RoomPlanner rooms;
    @Autowired CalendarService calendar;
    @Autowired NotificationService alerts;
    @Autowired MemberRepository members;
    @Autowired OrganizerJobs jobs;
    @Autowired spring.study.admin.service.LedgerCheck ledger;

    @Test
    void emptyLedgerIsConsistent() {
        ledger.check();
        assertThat(ledger.latest().count()).isZero();
        assertThat(ledger.latest().checked()).isZero();
    }
    @MockitoBean ChatSendFacade sender;
    @MockitoBean SimpMessagingTemplate messaging;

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
        personal.respond(me, alert.getId(), new PersonalOrganizer.Action("HOUR", null, null));
        task = em.find(Todo.class, task.getId());
        assertThat(task.getRemindAt()).isAfter(ServiceTime.now());
        task.remindAt(ServiceTime.now().minusMinutes(1));
        jobs.reminders();
        assertThat(task.getRemindAt()).isNull();
        assertThat(calendar.month(me, YearMonth.from(ServiceTime.today()))).hasSize(1);
        assertThat(calendar.month(other, YearMonth.from(ServiceTime.today()))).isEmpty();
        assertThatThrownBy(() -> personal.respond(other, alert.getId(), new PersonalOrganizer.Action("DONE", null, null)))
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
        assertThat(rooms.detail(me, "r")).containsKey("polls");
        var time = ServiceTime.now().plusDays(1);
        rooms.confirm(me, "r", new RoomPlanner.Meeting(choice.getId(), 1, time));
        assertThat(calendar.month(me, YearMonth.from(time))).singleElement().satisfies(entry -> assertThat(entry.title()).contains("저녁"));
        rooms.schedule(me, "r", new RoomPlanner.Schedule("안녕하세요", time));
        var pending = personal.summary(me).pending();
        assertThat(pending).hasSize(1);
        personal.cancel(me, pending.get(0).id());
        assertThat(personal.summary(me).pending()).isEmpty();
        org.mockito.Mockito.doReturn(org.springframework.http.ResponseEntity.ok().build())
                .when(sender).messageSend(org.mockito.ArgumentMatchers.any());
        rooms.invite(me, "r");
        org.mockito.Mockito.verify(sender).messageSend(org.mockito.ArgumentMatchers.argThat(message ->
                message.getMessage().equals("옥상 놀이터에 초대합니다.\n/playground")
                        && message.getEmail().equals(me.getEmail()) && message.getRoomId().equals("r")));
        assertThatThrownBy(() -> rooms.invite(member("outsider"), "r"))
                .isInstanceOf(ResponseStatusException.class);
        org.mockito.Mockito.verifyNoMoreInteractions(sender);
        assertThatThrownBy(() -> rooms.settings(member("other"), "r", new RoomPlanner.Settings("NORMAL", null)))
                .isInstanceOf(ResponseStatusException.class);
    }

    private Member member(String name) {
        String phone = "010" + String.format("%08d", Integer.toUnsignedLong(name.hashCode()) % 100000000);
        return members.saveAndFlush(Member.builder().email(name + "@example.test").name(name).pwd("test-hash")
                .phone(phone).birth("2000-01-01").profile("profile.png").role(Role.USER).build());
    }
}
