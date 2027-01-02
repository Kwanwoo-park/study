package spring.study.studio.ops;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
public class AuditHistory {
    private static final int LIMIT = 30;
    private final EntityManager em;

    public record Page(List<Item> items, String nextCursor) {}
    public record Item(LocalDateTime at, Long actor, String label, long status) {}
    private record Row(LocalDateTime at, Long actor, String label, long status, Long id) {
        Item item() {
            return new Item(at, actor, AuditLabel.display(label), status);
        }
    }

    @Transactional(readOnly = true)
    public Page find(int days, Long actor, String result, String path, String cursor) {
        require(days == 1 || days == 7 || days == 30, "1일, 7일, 30일 중 선택해 주세요.");
        require(actor == null || actor > 0, "관리자 ID를 확인해 주세요.");
        require(Set.of("all", "success", "failed").contains(result), "처리 결과를 확인해 주세요.");
        String fragment = path.strip().toLowerCase(Locale.ROOT);
        require(fragment.length() <= 100 && fragment.chars().noneMatch(Character::isWhitespace),
                "요청 경로는 공백 없이 100자까지 입력해 주세요.");
        LocalDateTime now = ServiceTime.now();
        Cursor before = Cursor.parse(cursor, now);
        // Match the route token only, without searching the method or appended identifiers.
        List<Row> rows = em.createQuery("""
                select e.loggedAt, e.actor, e.label, e.amount, e.id from OpsEntry e
                where e.kind = 'audit' and e.loggedAt >= :since
                  and (e.loggedAt < :at or (e.loggedAt = :at and e.id < :id))
                  and (:actor is null or e.actor = :actor)
                  and (:result = 'all' or (:result = 'success' and e.amount between 200 and 399)
                       or (:result = 'failed' and e.amount >= 400))
                  and (:path = '' or (locate('?', e.label) = 0 and locate(:path, lower(e.label), locate('/', e.label))
                       between 1 and locate(' ', concat(e.label, ' '), locate('/', e.label))))
                order by e.loggedAt desc, e.id desc
                """, Row.class)
                .setParameter("since", now.minusDays(days))
                .setParameter("at", before.at()).setParameter("id", before.id())
                .setParameter("actor", actor).setParameter("result", result).setParameter("path", fragment)
                .setMaxResults(LIMIT + 1).getResultList();
        String next = null;
        if (rows.size() > LIMIT) {
            Row last = rows.get(LIMIT - 1);
            next = last.at() + "|" + last.id();
        }
        return new Page(rows.stream().limit(LIMIT).map(Row::item).toList(), next);
    }

    private record Cursor(LocalDateTime at, long id) {
        static Cursor parse(String value, LocalDateTime now) {
            if (value == null || value.isBlank()) return new Cursor(now, Long.MAX_VALUE);
            int split = value.indexOf('|');
            if (split > 0 && value.length() <= 64) {
                try {
                    LocalDateTime at = LocalDateTime.parse(value.substring(0, split));
                    long id = Long.parseLong(value.substring(split + 1));
                    if (id > 0 && at.getYear() >= 1000 && !at.isAfter(now)) return new Cursor(at, id);
                } catch (DateTimeParseException | NumberFormatException ignored) {
                    // Do not echo cursor contents.
                }
            }
            require(false, "관리 작업 조회 위치가 올바르지 않습니다.");
            return null;
        }
    }
}
