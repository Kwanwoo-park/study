package spring.study.studio.ops;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
public class ResourceHistory {
    private final EntityManager em;
    private static final long HOUR = Duration.ofHours(1).toMillis();

    @Transactional
    public void append(ResourcePoint point) {
        em.persist(point);
    }

    @Transactional(readOnly = true)
    public List<ResourcePoint> window(int days) {
        require(days == 1 || days == 7 || days == 30, "1일, 7일, 30일 중 선택해 주세요.");
        return em.createQuery("from ResourcePoint p where p.sampledAt >= :since order by p.sampledAt desc", ResourcePoint.class)
                .setParameter("since", System.currentTimeMillis() - days * 24 * HOUR).setMaxResults(2400).getResultList();
    }

    @Transactional
    public void compact(long now) {
        em.createQuery("delete from ResourcePoint p where p.sampledAt < :cutoff").setParameter("cutoff", now - 720 * HOUR).executeUpdate();
        long until = (now / HOUR - 24) * HOUR;
        List<ResourcePoint> rows = em.createQuery(
                "from ResourcePoint p where p.hourly = false and p.sampledAt < :until order by p.sampledAt", ResourcePoint.class)
                .setParameter("until", until).setMaxResults(360).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        if (rows.isEmpty()) return;
        record Bucket(long hour, String deployment) {}
        Map<Bucket, List<ResourcePoint>> buckets = rows.stream()
                .collect(Collectors.groupingBy(p -> new Bucket(p.sampledAt / HOUR, p.deployment)));
        buckets.values().forEach(bucket -> em.persist(ResourcePoint.hourly(bucket)));
        em.createQuery("delete from ResourcePoint p where p.id in :ids")
                .setParameter("ids", rows.stream().map(ResourcePoint::getId).toList()).executeUpdate();
    }
}
