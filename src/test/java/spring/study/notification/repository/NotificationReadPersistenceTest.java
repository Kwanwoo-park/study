package spring.study.notification.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import spring.study.H2JpaTest;
import spring.study.common.config.JacksonConfig;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.notification.component.NotificationStreams;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.Status;
import spring.study.notification.entity.NotificationPeriod;
import spring.study.notification.dto.NotificationHistoryResponse;
import spring.study.notification.dto.NotificationRealtimeEvent;
import spring.study.notification.facade.NotificationApiFacade;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@H2JpaTest
@Import(NotificationService.class)
class NotificationReadPersistenceTest {
    @Autowired NotificationRepository notifications;
    @Autowired MemberRepository members;
    @Autowired EntityManager entityManager;
    @Autowired NotificationService service;

    private NotificationApiFacade inbox() {
        return new NotificationApiFacade(service, mock(NotificationStreams.class));
    }

    @Test
    void groupedRepliesKeepTheNewestTargetAndBoardReadKey() {
        Member owner = member("reply-target@example.test");
        Notification first = service.createNotification(owner, "첫 답글", Group.REPLY, "42", 12L, 19L);
        Notification second = service.createNotification(owner, "새 답글", Group.REPLY, "42", 13L, 21L);
        assertThat(second.getId()).isEqualTo(first.getId());
        entityManager.flush();
        entityManager.clear();
        NotificationRealtimeEvent target = service.findHistory(owner, Group.REPLY, NotificationPeriod.ALL,
                LocalDateTime.now().plusSeconds(1), null, null).list().get(0);
        assertThat(target.url()).isEqualTo("42");
        assertThat(target.commentId()).isEqualTo(13L);
        assertThat(target.asRead().replyId()).isEqualTo(21L);
        service.markGroupUrlRead(owner, Group.REPLY, "42");
        assertThat(service.countUnread(owner)).isZero();
    }

    @Test
    void historyPagesWithoutDuplicatesAndExpandsThePeriodWithinTheOwnerAndGroup() {
        Member owner = member("history@example.test");
        Member other = member("other-history@example.test");
        LocalDateTime asOf = LocalDateTime.now().withNano(0);
        for (int index = 0; index < 32; index++) create(owner, "today-" + index, asOf.minusHours(1));
        Notification week = create(owner, "week", asOf.minusDays(2));
        Notification month = create(owner, "month", asOf.minusWeeks(2));
        Notification oldest = create(owner, "oldest", asOf.minusMonths(2));
        notifications.updateAll(owner.getId(), Status.READ, asOf);
        create(other, "other-owner", asOf.minusHours(1));
        create(owner, Group.ADMIN, "other-group", asOf.minusHours(1));

        NotificationHistoryResponse first = service.findHistory(owner, Group.CHAT, NotificationPeriod.DAY, asOf, null, null);
        assertThat(first.list()).hasSize(30);
        assertThat(first.hasMore()).isTrue();
        service.delete(first.nextBeforeId(), owner);
        NotificationHistoryResponse next = service.findHistory(owner, Group.CHAT, NotificationPeriod.DAY, asOf,
                first.nextBeforeTime(), first.nextBeforeId());
        assertThat(next.list()).hasSize(2).doesNotContainAnyElementsOf(first.list());
        assertThat(next.hasMore()).isFalse();

        NotificationHistoryResponse weekly = service.findHistory(owner, Group.CHAT, NotificationPeriod.WEEK, asOf,
                next.nextBeforeTime(), next.nextBeforeId());
        assertThat(weekly.list()).extracting(NotificationRealtimeEvent::id).containsExactly(week.getId());
        NotificationHistoryResponse monthly = service.findHistory(owner, Group.CHAT, NotificationPeriod.MONTH, asOf,
                weekly.nextBeforeTime(), weekly.nextBeforeId());
        assertThat(monthly.list()).extracting(NotificationRealtimeEvent::id).containsExactly(month.getId());
        NotificationHistoryResponse all = service.findHistory(owner, Group.CHAT, NotificationPeriod.ALL, asOf,
                monthly.nextBeforeTime(), monthly.nextBeforeId());
        assertThat(all.list()).extracting(NotificationRealtimeEvent::id).containsExactly(oldest.getId());
        assertThat(service.findHistory(owner, Group.ADMIN, NotificationPeriod.DAY, asOf, null, null).list()).hasSize(1);
    }

    @Test
    void unreadHistoryPrecedesRecentReadsEvenWhenItSpansPages() {
        Member owner = member("unread-history@example.test");
        LocalDateTime asOf = LocalDateTime.now().withNano(0);
        Notification today = create(owner, "today", asOf.minusHours(1));
        Notification week = create(owner, "week", asOf.minusDays(3));
        notifications.updateAll(owner.getId(), Status.READ, asOf);
        Notification oldest = create(owner, "oldest", asOf.minusMonths(2));
        for (int index = 0; index < 30; index++) create(owner, "old-" + index, asOf.minusWeeks(2));
        create(owner, "future", asOf.plusMinutes(1));

        NotificationHistoryResponse first = service.findHistory(owner, Group.CHAT, NotificationPeriod.DAY, asOf, null, null);
        assertThat(first.list()).hasSize(30).extracting(NotificationRealtimeEvent::readStatus).containsOnly("UNREAD");
        assertThat(first.hasMore()).isTrue();
        assertThat(first.nextBeforeStatus()).isEqualTo(Status.UNREAD);
        service.delete(first.nextBeforeId(), owner);
        NotificationHistoryResponse next = service.findHistory(owner, Group.CHAT, NotificationPeriod.DAY, asOf, first.nextBeforeTime(), first.nextBeforeId(), first.nextBeforeStatus());
        assertThat(next.list()).extracting(NotificationRealtimeEvent::id).containsExactly(oldest.getId(), today.getId());
        assertThat(service.findHistory(owner, Group.CHAT, NotificationPeriod.DAY, asOf, first.nextBeforeTime(), first.nextBeforeId()).list())
                .as("A client without beforeStatus must not skip the unread tail when the cursor row is deleted")
                .isEqualTo(next.list());
        assertThat(next.hasMore()).isFalse();
        assertThat(next.nextBeforeStatus()).isEqualTo(Status.READ);
        NotificationHistoryResponse weekly = service.findHistory(owner, Group.CHAT, NotificationPeriod.WEEK, asOf, next.nextBeforeTime(), next.nextBeforeId(), next.nextBeforeStatus());
        assertThat(weekly.list()).extracting(NotificationRealtimeEvent::id).containsExactly(week.getId());
    }

    @Test
    void markingAllReadDoesNotReplayTheFirstPageOrSkipAnOlderUnreadItem() {
        Member owner = member("history-snapshot@example.test");
        LocalDateTime asOf = LocalDateTime.now().withNano(0).minusMinutes(1);
        Notification earlierRead = create(owner, "read", asOf.minusMinutes(5));
        notifications.updateAll(owner.getId(), Status.READ, asOf);
        Notification last = create(owner, "old", asOf.minusDays(2));
        for (int index = 0; index < 30; index++) create(owner, "today-" + index, asOf.minusHours(1));

        var first = service.findHistory(owner, null, NotificationPeriod.DAY, asOf, null, null);
        assertThat(first.list()).hasSize(30);
        assertThat(first.unreadCounts()).singleElement().satisfies(count -> {
            assertThat(count.count()).isEqualTo(31);
            assertThat(count.latestTime()).isEqualTo(asOf.minusHours(1));
        });
        assertThat(service.updateAllRead(owner, asOf.plusSeconds(10))).isEqualTo(31);
        var next = service.findHistory(owner, null, NotificationPeriod.DAY, asOf, first.nextBeforeTime(), first.nextBeforeId(), first.nextBeforeStatus());
        assertThat(next.list()).extracting(NotificationRealtimeEvent::id).containsExactly(last.getId(), earlierRead.getId());
        assertThat(next.list()).extracting(NotificationRealtimeEvent::readStatus).containsOnly("READ");
        assertThat(next.hasMore()).isFalse();
        assertThat(service.findHistory(owner, null, NotificationPeriod.DAY, asOf, first.nextBeforeTime(), first.nextBeforeId()).list()).isEqualTo(next.list());
        assertThat(service.findHistory(owner, null, NotificationPeriod.DAY, asOf.plusSeconds(20), null, null).list().get(0).id()).isEqualTo(earlierRead.getId());
    }

    @Test
    void readsKeepTheRecordAndItsEventTimeUntilTheOwnerExplicitlyDeletesIt() {
        Member owner = member("retained@example.test");
        Member other = member("foreign@example.test");
        LocalDateTime eventTime = LocalDateTime.now().minusMonths(2).withNano(0);
        Notification notification = create(owner, "old-room", eventTime);

        NotificationApiFacade api = inbox();
        assertThat(api.updateAsRead(notification.getId(), other).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(service.countUnread(owner)).isOne();
        assertThat(service.findHistory(owner, null, NotificationPeriod.DAY, LocalDateTime.now(), null, null).list())
                .extracting(NotificationRealtimeEvent::id).containsExactly(notification.getId());
        assertThat(api.updateAsRead(notification.getId(), owner).getStatusCode()).isEqualTo(HttpStatus.OK);
        entityManager.flush();
        entityManager.clear();
        Notification read = notifications.findById(notification.getId()).orElseThrow();
        assertThat(read.getReadStatus()).isEqualTo(Status.READ);
        assertThat(read.getUpdateTime()).isEqualTo(eventTime);
        assertThat(read.getReadAt()).isNotNull();
        service.markReadIfOwner(notification.getId(), owner);
        assertThat(notifications.findById(notification.getId()).orElseThrow().getReadAt()).isEqualTo(read.getReadAt());
        assertThat(service.findHistory(owner, null, NotificationPeriod.DAY, LocalDateTime.now(), null, null).list()).isEmpty();
        assertThat(service.findHistory(owner, null, NotificationPeriod.ALL, LocalDateTime.now(), null, null).list())
                .extracting(NotificationRealtimeEvent::readStatus).containsExactly("READ");
        service.delete(notification.getId(), owner);
        entityManager.flush();
        assertThat(notifications.findById(notification.getId())).isEmpty();
        assertThat(service.findForDelivery(notification.getId())).isNull();

        Notification foreign = create(other, "foreign-room", eventTime);
        assertThatThrownBy(() -> service.delete(foreign.getId(), owner)).isInstanceOf(AccessDeniedException.class);
        assertThat(notifications.findById(foreign.getId())).isPresent();
    }

    private Member member(String email) {
        return members.saveAndFlush(Member.builder().email(email).pwd("unused").name("member").role(Role.USER)
                .phone("010" + Math.abs(email.hashCode())).birth("20000101").profile("profile.png").build());
    }

    @Test
    void bulkReadsRespectTargetAndDoNotReadMessagesNewerThanTheWatermark() {
        Member member = members.saveAndFlush(Member.builder().email("read@example.test").pwd("unused")
                .name("member").role(Role.USER).phone("01011112222").birth("20000101").profile("profile.png").build());
        LocalDateTime cutoff = LocalDateTime.now().withNano(0).minusMinutes(1);
        Notification old = create(member, "room-a", cutoff.minusMinutes(1));
        Notification anotherRoom = create(member, "room-b", cutoff.minusMinutes(1));
        Notification atCutoff = create(member, "room-a", cutoff);
        Notification newer = create(member, "room-a", cutoff.plusMinutes(1));
        service.markGroupUrlRead(member, Group.CHAT, "room-a", cutoff);
        assertThat(notifications.findById(old.getId()).orElseThrow().getReadAt()).isAfter(cutoff);
        assertThat(notifications.findById(old.getId()).orElseThrow().getReadStatus()).isEqualTo(Status.READ);
        assertThat(notifications.findById(atCutoff.getId()).orElseThrow().getReadStatus()).isEqualTo(Status.READ);
        assertThat(notifications.findById(anotherRoom.getId()).orElseThrow().getReadStatus()).isEqualTo(Status.UNREAD);
        notifications.updateAll(member.getId(), Status.READ, cutoff);
        assertThat(notifications.findById(anotherRoom.getId()).orElseThrow().getReadStatus()).isEqualTo(Status.READ);
        assertThat(notifications.findById(newer.getId()).orElseThrow().getReadStatus()).isEqualTo(Status.UNREAD);
    }

    @Test
    void inboxQueriesKeepPaginationAndGroupScopeWithoutLoadingOrReturningMemberEntities() {
        Member owner = member("owner@example.test");
        Member other = member("other@example.test");
        LocalDateTime revision = LocalDateTime.of(2026, 11, 15, 12, 0);
        Notification older = create(owner, "room-old", revision.minusMinutes(2));
        Notification newer = create(owner, "room-new", revision.minusMinutes(1));
        Notification otherGroup = create(owner, Group.ADMIN, "admin", revision);
        create(other, "room-other", revision.plusMinutes(1));

        NotificationApiFacade api = inbox();
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        Statistics stats = entityManager.unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long loaded = stats.getEntityLoadCount();
            JsonNode first = mapper.valueToTree(api.load(owner, 0, 2).getBody());
            assertThat(first.path("list").findValuesAsText("id"))
                    .containsExactly(otherGroup.getId().toString(), newer.getId().toString());
            assertThat(first.path("totalCount").asLong()).isEqualTo(3);
            assertThat(first.path("nextCursor").asInt()).isEqualTo(2);
            assertThat(first.at("/list/0").has("member")).isFalse();

            long before = stats.getPrepareStatementCount();
            JsonNode last = mapper.valueToTree(api.load(owner, 1, 2).getBody());
            assertThat(last.path("list").findValuesAsText("id")).containsExactly(older.getId().toString());
            assertThat(last.path("totalCount").asLong()).isEqualTo(3);
            assertThat(last.path("nextCursor").asInt()).isZero();
            JsonNode chat = mapper.valueToTree(api.loadByGroup(owner, Group.CHAT).getBody());
            assertThat(chat.path("list").findValuesAsText("id"))
                    .containsExactly(newer.getId().toString(), older.getId().toString());
            assertThat(chat.path("totalCount").asLong()).isEqualTo(2);
            assertThat(stats.getPrepareStatementCount() - before).isEqualTo(2);

            NotificationHistoryResponse history = service.findHistory(owner, Group.CHAT, NotificationPeriod.ALL,
                    revision.plusDays(1), null, null);
            assertThat(history.list()).extracting(NotificationRealtimeEvent::memberId).containsOnly(owner.getId());
            assertThat(stats.getEntityLoadCount()).isEqualTo(loaded);
        } finally {
            stats.setStatisticsEnabled(enabled);
        }
    }

    private Notification create(Member member, String url, LocalDateTime revision) {
        return create(member, Group.CHAT, url, revision);
    }

    private Notification create(Member member, Group group, String url, LocalDateTime revision) {
        Notification notification = notifications.saveAndFlush(Notification.builder().member(member).message("message")
                .notiGroup(group).readStatus(Status.UNREAD).url(url).build());
        entityManager.createQuery("update Notification n set n.updateTime = :revision where n.id = :id")
                .setParameter("revision", revision).setParameter("id", notification.getId()).executeUpdate();
        entityManager.clear();
        return notification;
    }
}
