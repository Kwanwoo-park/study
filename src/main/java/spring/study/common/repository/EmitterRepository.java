package spring.study.common.repository;

import org.springframework.stereotype.Repository;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Repository
public class EmitterRepository {
    private static final int MAX_CACHED_EVENTS_PER_MEMBER = 100;
    // Retain read watermarks even when the last tab disconnects. Reject events older
    // than this same horizon so expired watermarks cannot resurrect old popups.
    private static final long CACHE_RETENTION_HOURS = 1;
    private static final Comparator<NotificationRealtimeEvent> BY_REVISION = Comparator
            .comparing(NotificationRealtimeEvent::revisionTime, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(NotificationRealtimeEvent::id);

    private final Map<String, SseEmitter> emitters = new ConcurrentHashMap<>();
    private final Map<String, Map<Long, NotificationRealtimeEvent>> eventsByMember = new HashMap<>();
    private final Map<Long, Map<String, NotificationReadState>> readStates = new HashMap<>();
    private long nextCleanupAt;

    public SseEmitter save(String emitterId, SseEmitter sseEmitter) {
        emitters.put(emitterId, sseEmitter);
        return sseEmitter;
    }

    public synchronized NotificationRealtimeEvent saveEventCache(String memberId, NotificationRealtimeEvent event) {
        cleanupExpired();
        NotificationRealtimeEvent incoming = applyKnownReadStates(memberId, event);
        if (incoming == null) return null;

        Map<Long, NotificationRealtimeEvent> events = eventsByMember.computeIfAbsent(memberId, key -> new HashMap<>());
        NotificationRealtimeEvent cached = events.get(incoming.id());
        if (cached != null && shouldKeepCached(cached, incoming)) return null;

        events.put(incoming.id(), incoming);
        if (events.size() > MAX_CACHED_EVENTS_PER_MEMBER) {
            NotificationRealtimeEvent oldest = events.values().stream().min(BY_REVISION).orElseThrow();
            events.remove(oldest.id());
        }
        return incoming;
    }

    private NotificationRealtimeEvent applyKnownReadStates(String memberId, NotificationRealtimeEvent notification) {
        if (!memberId.equals(String.valueOf(notification.memberId())) || notification.id() == null) return null;
        LocalDateTime revision = notification.revisionTime();
        if (revision != null && revision.isBefore(expirationCutoff())) return null;
        if ("READ".equals(notification.readStatus()) && revision != null) {
            remember(new NotificationReadState(notification.memberId(), notification.id(), null, null, revision));
        }
        for (NotificationReadState read : readStates.getOrDefault(notification.memberId(), Map.of()).values()) {
            if (read.matches(notification)) return notification.asRead();
        }
        return notification;
    }

    private boolean shouldKeepCached(NotificationRealtimeEvent cached, NotificationRealtimeEvent incoming) {
        int order = BY_REVISION.compare(incoming, cached);
        if (order < 0 || incoming.equals(cached)) return true;
        // A late unread event cannot reopen the same revision after it was read.
        return order == 0 && "READ".equals(cached.readStatus()) && !"READ".equals(incoming.readStatus());
    }

    public synchronized boolean applyReadState(NotificationReadState read) {
        cleanupExpired();
        if (read.readBefore().isBefore(expirationCutoff()) || !remember(read)) return false;
        Map<Long, NotificationRealtimeEvent> events = eventsByMember.get(read.memberId().toString());
        if (events != null) events.replaceAll((id, event) -> read.matches(event) ? event.asRead() : event);
        return true;
    }

    private boolean remember(NotificationReadState read) {
        Map<String, NotificationReadState> memberStates = readStates.computeIfAbsent(read.memberId(), key -> new HashMap<>());
        NotificationReadState previous = memberStates.get(read.scopeKey());
        if (previous != null && !read.readBefore().isAfter(previous.readBefore())) return false;
        memberStates.put(read.scopeKey(), read);
        return true;
    }

    public synchronized void cleanupExpired() {
        long now = System.currentTimeMillis();

        if (now < nextCleanupAt) return;

        nextCleanupAt = now + 30000;
        LocalDateTime cutoff = expirationCutoff();
        readStates.values().forEach(states -> states.values().removeIf(read -> read.readBefore().isBefore(cutoff)));
        readStates.values().removeIf(Map::isEmpty);
        eventsByMember.values().forEach(events -> events.values().removeIf(event ->
                event.revisionTime() != null && event.revisionTime().isBefore(cutoff)));
        eventsByMember.values().removeIf(Map::isEmpty);
    }

    private LocalDateTime expirationCutoff() {
        return LocalDateTime.now().minusHours(CACHE_RETENTION_HOURS);
    }

    public Map<String, SseEmitter> findAllEmitters() {
        return new HashMap<>(emitters);
    }

    public Map<String, SseEmitter> findMemberEmitters(String memberId) {
        String emitterPrefix = memberId + "_";

        return emitters.entrySet().stream()
                .filter(entry -> entry.getKey().startsWith(emitterPrefix))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public synchronized List<NotificationRealtimeEvent> findCachedEvents(String memberId) {
        cleanupExpired();
        return eventsByMember.getOrDefault(memberId, Map.of()).values().stream().sorted(BY_REVISION).toList();
    }

    public void deleteById(String emitterId) {
        emitters.remove(emitterId);
    }

    public synchronized void clearMemberEvents(String memberId) {
        eventsByMember.remove(memberId);
    }
}
