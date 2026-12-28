package spring.study.admin.dto;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only allow-listed counters and states may leave the Redis INFO response. */
public record RedisStats(Long uptimeSeconds, Long clients, Long blockedClients, Long pubsubChannels,
                         Memory memory, Activity activity, Persistence persistence, List<Database> databases) {
    public record Memory(Long usedBytes, Long rssBytes, Long peakBytes, Long maxBytes, String policy) {}
    public record Activity(Long opsPerSecond, Long hits, Long misses, Long expired, Long evicted, Long rejected) {}
    public record Persistence(Boolean aofEnabled, String aofWrite, String rdbSave, Long lastSaveSeconds) {}
    public record Database(int index, long keys, long expires) {}

    private static final Pattern DB = Pattern.compile("db([0-9]{1,9})");
    private static final Pattern COUNTS = Pattern.compile("keys=([0-9]+),expires=([0-9]+)(?:,.*)?");
    private static final Set<String> POLICIES = Set.of("noeviction", "allkeys-lru", "allkeys-lfu", "allkeys-random",
            "volatile-lru", "volatile-lfu", "volatile-random", "volatile-ttl", "allkeys-lrm", "volatile-lrm");

    public static RedisStats from(Properties info) {
        Memory memory = new Memory(number(info, "used_memory"), number(info, "used_memory_rss"),
                number(info, "used_memory_peak"), number(info, "maxmemory"), known(info, "maxmemory_policy", POLICIES));
        Activity activity = new Activity(number(info, "instantaneous_ops_per_sec"), number(info, "keyspace_hits"),
                number(info, "keyspace_misses"), number(info, "expired_keys"), number(info, "evicted_keys"),
                number(info, "rejected_connections"));
        Boolean aof = switch (info.getProperty("aof_enabled", "")) {
            case "1" -> true;
            case "0" -> false;
            default -> null;
        };
        Persistence persistence = new Persistence(aof, known(info, "aof_last_write_status", Set.of("ok", "err")),
                known(info, "rdb_last_bgsave_status", Set.of("ok", "err")), number(info, "rdb_last_save_time"));
        return new RedisStats(number(info, "uptime_in_seconds"), number(info, "connected_clients"),
                number(info, "blocked_clients"), number(info, "pubsub_channels"), memory, activity, persistence, databases(info));
    }

    private static List<Database> databases(Properties info) {
        ArrayList<Database> rows = new ArrayList<>();
        for (String key : info.stringPropertyNames()) {
            Matcher db = DB.matcher(key);
            if (!db.matches()) continue;
            Matcher counts = COUNTS.matcher(info.getProperty(key));
            // A partial list would show a misleading total. Keep the other INFO sections available.
            if (!counts.matches()) return null;
            try {
                long keys = Long.parseLong(counts.group(1));
                long expires = Long.parseLong(counts.group(2));
                if (expires > keys) return null;
                rows.add(new Database(Integer.parseInt(db.group(1)), keys, expires));
            } catch (NumberFormatException invalid) {
                return null;
            }
        }
        rows.sort(Comparator.comparingInt(Database::index));
        return List.copyOf(rows);
    }

    private static Long number(Properties info, String key) {
        String value = info.getProperty(key);
        if (value == null) return null;
        try {
            long parsed = Long.parseLong(value);
            return parsed >= 0 ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static String known(Properties info, String key, Set<String> allowed) {
        String value = info.getProperty(key, "");
        return allowed.contains(value) ? value : null;
    }
}
