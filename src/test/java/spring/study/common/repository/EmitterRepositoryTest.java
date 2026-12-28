package spring.study.common.repository;

import org.junit.jupiter.api.Test;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class EmitterRepositoryTest {

    @Test
    void readsUpdateCacheAndSurviveDisconnectToBlockDelayedEvents() {
        EmitterRepository repository = new EmitterRepository();
        LocalDateTime now = LocalDateTime.now();
        NotificationRealtimeEvent unread = event(1L, 7L, "room", now.minusMinutes(1), "UNREAD");
        repository.saveEventCache("7", unread);
        repository.applyReadState(new NotificationReadState(7L, 1L, null, null, now));
        assertThat(repository.findCachedEvents("7")).containsExactly(unread.asRead());
        repository.clearMemberEvents("7");
        assertThat(repository.saveEventCache("7", unread)).isEqualTo(unread.asRead());
        assertThat(repository.saveEventCache("7", event(1L, 7L, "room", now.plusSeconds(1), "UNREAD")))
                .isEqualTo(event(1L, 7L, "room", now.plusSeconds(1), "UNREAD"));
    }

    @Test
    void cacheLimitReplayOrderAndReadsAreScopedToEachMember() {
        EmitterRepository repository = new EmitterRepository();
        LocalDateTime now = LocalDateTime.now();
        NotificationRealtimeEvent other = event(1L, 70L, "room", now.minusMinutes(5), "UNREAD");
        repository.saveEventCache("70", other);
        for (long id = 101; id > 0; id--) {
            repository.saveEventCache("7", event(id, 7L, "room", now.minusSeconds(102 - id), "UNREAD"));
        }

        assertThat(repository.findCachedEvents("7")).hasSize(100)
                .extracting(NotificationRealtimeEvent::id).isSorted().startsWith(2L).endsWith(101L);
        repository.applyReadState(new NotificationReadState(7L, null, null, null, now));
        assertThat(repository.findCachedEvents("7")).allMatch(event -> "READ".equals(event.readStatus()));
        assertThat(repository.findCachedEvents("70")).containsExactly(other);
        repository.clearMemberEvents("7");
        assertThat(repository.findCachedEvents("7")).isEmpty();
        assertThat(repository.findCachedEvents("70")).containsExactly(other);
    }

    private NotificationRealtimeEvent event(Long id, Long memberId, String url, LocalDateTime revision, String state) {
        return new NotificationRealtimeEvent(id, memberId, "message", state, "CHAT", url, revision, revision, null, null, null);
    }

}
