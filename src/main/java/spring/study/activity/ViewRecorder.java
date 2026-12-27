package spring.study.activity;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import spring.study.kafka.component.MessageProducer;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
@Slf4j
public class ViewRecorder {
    public record View(long viewer, long post, boolean publicFree) {}
    private final MessageProducer producer;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private spring.study.common.cache.StudyCache cache;
    private final Map<View, Long> recent = new LinkedHashMap<>();

    @EventListener
    public void record(View view) {
        long now = System.currentTimeMillis();
        String key = "study:view:" + view.viewer() + ":" + view.post();
        String token = java.util.UUID.randomUUID().toString();
        Boolean acquired = cache == null ? null : cache.claim(key,token,java.time.Duration.ofMinutes(10));
        if (Boolean.FALSE.equals(acquired)) return;
        synchronized (recent) {
            if (recent.getOrDefault(view, 0L) > now - 600_000) return;
            if (recent.size() >= 10000) recent.remove(recent.keySet().iterator().next());
            recent.put(view, now);
        }
        try {
            producer.view(Activity.of(Activity.Kind.VIEW, view.viewer(), view.post(), null));
        } catch (RuntimeException failure) {
            if (Boolean.TRUE.equals(acquired)) cache.release(key,token);
            synchronized (recent) { recent.remove(view, now); }
            log.warn("View analytics unavailable: {}", failure.getClass().getSimpleName());
        }
    }
}
