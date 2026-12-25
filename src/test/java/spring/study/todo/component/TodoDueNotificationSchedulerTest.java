package spring.study.todo.component;

import spring.study.common.time.ServiceTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.component.TransactionRunner;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.kafka.component.MessageProducer;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.repository.NotificationRepository;
import spring.study.notification.service.NotificationService;
import spring.study.todo.repository.TodoRepository;
import spring.study.todo.dto.TodoResponseDto;
import spring.study.todo.entity.TodoFrequency;
import spring.study.todo.service.TodoService;
import spring.study.todo.service.TodoSeriesService;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({TodoDueNotificationScheduler.class, TodoService.class, TodoSeriesService.class, NotificationService.class, TransactionRunner.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TodoDueNotificationSchedulerTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @Autowired private TodoDueNotificationScheduler scheduler;
    @Autowired private TodoService todos;
    @Autowired private TodoRepository todoRepository;
    @Autowired private TodoSeriesService series;
    @Autowired private TransactionRunner transactions;
    @Autowired private MemberRepository members;
    @Autowired private NotificationRepository notifications;
    @MockitoBean private MessageProducer producer;

    @Test
    void notifiesEachOwnerOncePerIncompleteTodoOnItsDueDate() {
        Member owner = createMember("due-owner@example.test", "01011112222");
        Member other = createMember("due-other@example.test", "01022223333");
        Long dueId = todos.create("오늘 제출", TODAY.minusDays(2), TODAY, owner, null).id();
        String preview = "🌱".repeat(100);
        todos.create(preview + "🌱", TODAY, owner);
        todos.create("다른 회원의 할 일", TODAY, other);
        todos.create("날짜 없는 할 일", owner);
        todos.create("지난 마감일", TODAY.minusDays(1), owner);
        Long futureId = todos.create("마감일 변경", TODAY, TODAY.plusDays(1), owner, null).id();
        Long completedId = todos.create("이미 완료한 일", TODAY, owner).id();
        todos.updateCompletion(completedId, true, owner);

        scheduler.sendDueNotifications(TODAY);
        scheduler.sendDueNotifications(TODAY);

        assertThat(notifications.findByMember(owner))
                .allSatisfy(notification -> {
                    assertThat(notification.getNotiGroup()).isEqualTo(Group.ADMIN);
                    assertThat(notification.getUrl()).isEqualTo("/todo");
                })
                .extracting(Notification::getMessage)
                .containsExactlyInAnyOrder("오늘 마감인 할 일 · 오늘 제출", "오늘 마감인 할 일 · " + preview + "…");
        assertThat(notifications.findByMember(other)).extracting(Notification::getMessage)
                .containsExactly("오늘 마감인 할 일 · 다른 회원의 할 일");

        todos.updateDueDate(futureId, TODAY, owner);
        todos.updateDueDate(dueId, TODAY.plusDays(1), owner);
        scheduler.sendDueNotifications(TODAY);
        assertThat(notifications.countByMember(owner)).isEqualTo(3);

        scheduler.sendDueNotifications(TODAY.plusDays(1));
        assertThat(notifications.countByMember(owner)).isEqualTo(4);
        assertThat(todoRepository.findById(dueId).orElseThrow().getDueNotifiedOn()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void retriesTheFailedReminderAndKeepsOtherReminders() {
        Member owner = createMember("due-retry@example.test", "01033334444");
        LocalDate date = TODAY.plusDays(7);
        Long retryId = todos.create("저장 재시도", date, owner).id();
        todos.create("다른 할 일", date, owner);
        doThrow(new IllegalStateException("outbox unavailable")).doNothing()
                .when(producer).onApplicationEvent(argThat(event ->
                        notifications.findById(event.getPayload().notificationId()).orElseThrow()
                                .getMessage().endsWith("저장 재시도")));

        scheduler.sendDueNotifications(date);

        assertThat(todoRepository.findById(retryId).orElseThrow().getDueNotifiedOn()).isNull();
        assertThat(notifications.findByMember(owner)).extracting(Notification::getMessage)
                .containsExactly("오늘 마감인 할 일 · 다른 할 일");

        scheduler.sendDueNotifications(date);
        assertThat(todoRepository.findById(retryId).orElseThrow().getDueNotifiedOn()).isEqualTo(date);
        assertThat(notifications.findByMember(owner)).extracting(Notification::getMessage)
                .containsExactlyInAnyOrder("오늘 마감인 할 일 · 다른 할 일", "오늘 마감인 할 일 · 저장 재시도");
    }

    @Test
    void weeklyOccurrencesKeepTheirOwnEditsCompletionAndReminders() {
        Member owner = createMember("weekly@example.test", "01044445555");
        Member other = createMember("weekly-other@example.test", "01055556666");
        LocalDate today = ServiceTime.today();
        LocalDate sunday = today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY));
        TodoResponseDto first = start(owner, TodoFrequency.WEEKLY, sunday);
        todos.updateDueDate(first.id(), sunday.plusDays(1), owner);
        todos.updateCompletion(first.id(), true, owner);

        LocalDate third = sunday.plusWeeks(2);
        CompletableFuture.allOf(
                CompletableFuture.runAsync(() -> scheduler.sendDueNotifications(third)),
                CompletableFuture.runAsync(() -> scheduler.sendDueNotifications(third))
        ).join();
        var pending = todos.findByMember(owner, false, 0, 10);
        assertThat(pending).extracting(TodoResponseDto::dueDate)
                .containsExactlyInAnyOrder(sunday.plusWeeks(1), third);
        assertThat(pending).allSatisfy(todo -> {
            assertThat(todo.seriesId()).isEqualTo(first.seriesId());
            assertThat(todo.frequency()).isEqualTo(TodoFrequency.WEEKLY);
            assertThat(todo.sourceUrl()).isEqualTo("/board/view?id=7");
            assertThat(todo.repeatActive()).isTrue();
        });
        assertThat(todos.findCompletedForWeek(owner, today, today.plusDays(1)))
                .extracting(TodoResponseDto::id).containsExactly(first.id());
        assertThat(notifications.countByMember(owner)).isOne();
        assertThatThrownBy(() -> series.stop(first.seriesId(), other)).isInstanceOf(ResourceNotFoundException.class);
        series.stop(first.seriesId(), owner);
        series.stop(first.seriesId(), owner);
        scheduler.sendDueNotifications(third.plusWeeks(1));
        var history = todos.findByMember(owner, null, 0, 10);
        assertThat(history).hasSize(3).noneMatch(TodoResponseDto::repeatActive);
    }

    @Test
    void dailySeriesKeepsItsFirstDateAndCatchesUpFromRegistration() {
        Member owner = createMember("daily@example.test", "01066667777");
        LocalDate today = ServiceTime.today();
        assertThatThrownBy(() -> start(owner, TodoFrequency.DAILY, null)).isInstanceOf(IllegalArgumentException.class);
        var first = start(owner, TodoFrequency.DAILY, today.minusWeeks(1));
        scheduler.sendDueNotifications(today.plusDays(1));
        scheduler.sendDueNotifications(today.plusDays(1));
        assertThat(todos.findByMember(owner, null, 0, 10)).extracting(TodoResponseDto::dueDate)
                .containsExactlyInAnyOrder(first.dueDate(), today, today.plusDays(1));
        assertThat(notifications.countByMember(owner)).isOne();
        series.stop(first.seriesId(), owner);
    }

    private TodoResponseDto start(Member owner, TodoFrequency frequency, LocalDate firstDue) {
        return transactions.write(() -> {
            var rule = series.start(owner, "독서 회고", "/board/view?id=7", frequency, firstDue);
            return todos.createOccurrence(rule, firstDue);
        });
    }

    private Member createMember(String email, String phone) {
        return members.save(Member.builder().email(email).pwd("unused").name("회원").role(Role.USER)
                .phone(phone).birth("20000101").profile("profile.png").build());
    }
}
