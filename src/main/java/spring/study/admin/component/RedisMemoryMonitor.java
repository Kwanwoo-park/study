package spring.study.admin.component;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.Map;
import java.util.Properties;

@Component
public class RedisMemoryMonitor {
    private final RedisTemplate<String, String> redis;
    private volatile Map<String, Object> latest = Map.of("available", false);

    public RedisMemoryMonitor(@Qualifier("redisTemplate") RedisTemplate<String, String> redis) {
        this.redis = redis;
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 5000)
    public void sample() {
        try {
            Properties info = redis.execute((RedisCallback<Properties>) connection -> connection.serverCommands().info("memory"));
            if (info == null) throw new IllegalStateException("Missing Redis memory statistics");
            latest = Map.of("available", true, "usedBytes", Long.parseLong(info.getProperty("used_memory")),
                    "rssBytes", Long.parseLong(info.getProperty("used_memory_rss")), "sampledAt", System.currentTimeMillis());
        } catch (RuntimeException unavailable) {
            // INFO may be forbidden by the deployment's ACL. Do not require it for dashboard access.
            latest = Map.of("available", false);
        }
    }

    public Map<String, Object> snapshot() {
        return latest;
    }
}
