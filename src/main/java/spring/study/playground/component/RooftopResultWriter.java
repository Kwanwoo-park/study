package spring.study.playground.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@Slf4j
@RequiredArgsConstructor
class RooftopResultWriter {
    private static final long FIRST_DELAY_MS = 2_000;
    private static final long MAX_DELAY_MS = 300_000;
    private final RooftopRoom room;
    private final RooftopGrowth growth;
    private final Map<String, Retry> retries = new HashMap<>();
    private int deferredCount;
    private long earliestRetry = Long.MIN_VALUE;

    private record Retry(long delay, long dueAt) {}

    /** The socket only needs to refresh each affected player once per flush. */
    synchronized Set<Long> flush(long now) {
        // This is the only consumer. New matches wake the queue even during backoff.
        int count = room.pendingCount();
        if (count == 0 || (count == deferredCount && now < earliestRetry)) return Set.of();

        HashSet<Long> updated = new HashSet<>();
        HashSet<Long> blocked = new HashSet<>();
        deferredCount = 0;
        earliestRetry = Long.MAX_VALUE;
        for (List<RooftopRoom.Outcome> match : room.pendingResults()) {
            String id = match.get(0).id();
            Retry retry = retries.get(id);
            // Preserve the daily bonus order, including matches involving both players.
            boolean waiting = retry != null && now < retry.dueAt();
            boolean behindPlayer = match.stream().anyMatch(side -> blocked.contains(side.member()));
            if (!waiting && !behindPlayer && save(match, retry, now)) {
                retries.remove(id);
                room.recorded(id);
                match.forEach(side -> updated.add(side.member()));
            } else {
                if (waiting) earliestRetry = Math.min(earliestRetry, retry.dueAt());
                match.forEach(side -> blocked.add(side.member()));
                deferredCount++;
            }
        }
        return updated;
    }

    private boolean save(List<RooftopRoom.Outcome> match, Retry previous, long now) {
        try {
            growth.record(match);
            return true;
        } catch (RuntimeException failure) {
            String id = match.get(0).id();
            long delay = previous == null ? FIRST_DELAY_MS : Math.min(previous.delay() * 2, MAX_DELAY_MS);
            retries.put(id, new Retry(delay, now + delay));
            earliestRetry = Math.min(earliestRetry, now + delay);
            log.warn("Rooftop match {} will retry in {} ms", id, delay, failure);
            return false;
        }
    }
}
