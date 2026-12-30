package spring.study.studio.ops;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.MessageType;
import spring.study.common.time.ServiceTime;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class UsageStatistics {
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm");
    private final EntityManager em;

    public record Trends(List<Day> daily, List<Hour> hourly) {}
    public record Day(LocalDate date, long signups, Double signupChangePercent, long posts, long comments,
                      long activeRooms, long messages) {}
    public record Hour(String hour, Integer peakOnline) {}

    @Transactional(readOnly = true)
    public Trends trends(LocalDateTime now) {
        return new Trends(daily(now), hourly(now));
    }

    private List<Day> daily(LocalDateTime now) {
        LocalDate first = now.toLocalDate().minusDays(6);
        LocalDateTime start = first.atStartOfDay();
        // Include one more signup day so the first displayed day also has a baseline.
        Map<LocalDate, Long> signups = counts("member e", start.minusDays(1), now);
        Map<LocalDate, Long> posts = counts("board e", start, now);
        // The board entity restriction excludes drafts, scheduled and trashed posts from all three queries.
        Map<LocalDate, Long> comments = counts("comment e join e.board b", start, now);
        counts("reply e join e.comment c join c.board b", start, now)
                .forEach((date, count) -> comments.merge(date, count, Long::sum));

        record Chat(LocalDate date, long rooms, long messages) {}
        Map<LocalDate, Chat> chats = new HashMap<>();
        for (Chat row : em.createQuery("""
                select cast(m.registerTime as LocalDate), count(distinct m.room.id), count(m.id)
                from message m where m.registerTime between :start and :now and m.room is not null
                    and m.type in (:text, :image) and (m.status = :active or m.status is null)
                group by cast(m.registerTime as LocalDate)
                """, Chat.class).setParameter("start", start).setParameter("now", now)
                .setParameter("text", MessageType.TALK).setParameter("image", MessageType.IMAGE)
                .setParameter("active", ChatMessageStatus.ACTIVE).getResultList()) {
            chats.put(row.date(), row);
        }

        List<Day> days = new ArrayList<>(7);
        long previous = signups.getOrDefault(first.minusDays(1), 0L);
        for (int i = 0; i < 7; i++) {
            LocalDate date = first.plusDays(i);
            long count = signups.getOrDefault(date, 0L);
            Double change = previous == 0 ? null : Math.round(1000.0 * (count - previous) / previous) / 10.0;
            Chat chat = chats.getOrDefault(date, new Chat(date, 0, 0));
            days.add(new Day(date, count, change, posts.getOrDefault(date, 0L), comments.getOrDefault(date, 0L),
                    chat.rooms(), chat.messages()));
            previous = count;
        }
        return days;
    }

    private Map<LocalDate, Long> counts(String source, LocalDateTime start, LocalDateTime now) {
        record Count(LocalDate date, long count) {}
        Map<LocalDate, Long> result = new HashMap<>();
        for (Count row : em.createQuery("""
                select cast(e.registerTime as LocalDate), count(e.id) from %s
                where e.registerTime between :start and :now
                group by cast(e.registerTime as LocalDate)
                """.formatted(source), Count.class)
                .setParameter("start", start).setParameter("now", now).getResultList()) {
            result.put(row.date(), row.count());
        }
        return result;
    }

    private List<Hour> hourly(LocalDateTime now) {
        LocalDateTime start = now.truncatedTo(ChronoUnit.HOURS).minusHours(23);
        long fromMillis = start.atZone(ServiceTime.ZONE).toInstant().toEpochMilli();
        long toMillis = now.atZone(ServiceTime.ZONE).toInstant().toEpochMilli();
        // Multiple deployments can sample the same online user population. Never sum across instances.
        Map<Long, Integer> peaks = new HashMap<>();
        for (Object[] row : em.createQuery("""
                select p.sampledAt - mod(p.sampledAt, 3600000), max(p.peakOnline)
                from ResourcePoint p where p.sampledAt between :start and :now and p.peakOnline is not null
                group by p.sampledAt - mod(p.sampledAt, 3600000)
                """, Object[].class).setParameter("start", fromMillis).setParameter("now", toMillis).getResultList()) {
            peaks.put(((Number) row[0]).longValue(), (Integer) row[1]);
        }
        List<Hour> hours = new ArrayList<>(24);
        for (int i = 0; i < 24; i++) {
            hours.add(new Hour(HOUR.format(start.plusHours(i)), peaks.get(fromMillis + 3_600_000L * i)));
        }
        return hours;
    }
}
