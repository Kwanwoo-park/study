package spring.study.studio.video;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.entity.RecommendedVideo;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

import static spring.study.common.web.RequestChecks.require;
import static spring.study.studio.MemberMark.Kind.VIDEO_LIKE;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VideoCatalog {
    static final int MAX_PAGE = 100_000;
    private static final int PAGE_SIZE = 24;
    private final EntityManager em;

    public record Card(int id, String title, String cover, String category, String duration, long views, long likes, boolean liked, int elapsed, int total, boolean finished, LocalDateTime seen) {}
    public record Analytics(int id, String title, long viewers, long averageSeconds, long completion) {}

    private record Listing(RecommendedVideo video, VideoWatch watch, long likes, int liked) {
        Card card(VideoItem item) {
            int duration = watch == null ? 0 : watch.duration;
            return new Card(item.id(), item.displayTitle(), item.cover(), item.category(), item.duration(), item.viewCount(),
                    likes, liked == 1, watch == null ? 0 : watch.elapsed, Objects.requireNonNullElse(item.durationSeconds(), duration),
                    watch != null && watch.finished, watch == null ? null : watch.lastSeen);
        }
    }

    private record ViewingStats(RecommendedVideo video, long viewers, Double average, long finished) {
        Analytics report() {
            VideoItem item = VideoItem.from(video);
            return new Analytics(item.id(), item.displayTitle(), viewers, average == null ? 0 : Math.round(average),
                    viewers == 0 ? 0 : Math.round(100.0 * finished / viewers));
        }
    }

    public List<Card> list(Member viewer, String mode, String query, String category, int page, List<Integer> ids) {
        require(page >= 0 && page <= MAX_PAGE && query.length() <= 120 && category.length() <= 30, "검색 조건을 확인해 주세요.");
        require(ids.size() <= VideoPlaylist.MAX_TRACKS, "영상을 100개까지 선택해 주세요.");
        String order = switch (mode) {
            case "popular" -> "count(l.id) desc, v.viewCount desc, v.id desc";
            case "history", "resume" -> "w.lastSeen desc, v.id desc";
            default -> "v.id desc";
        };
        String filter = switch (mode) {
            case "history" -> " and w.id is not null";
            case "resume" -> " and w.elapsed > 0 and w.finished=false";
            case "liked" -> " and exists(select x.id from MemberMark x where x.owner=:me and x.kind=:kind and x.target=cast(v.id as string))";
            default -> "";
        };
        String jpql = """
            select v, w, count(l.id), max(case when l.owner=:me then 1 else 0 end)
            from RecommendedVideo v left join VideoWatch w on w.video=v and w.owner=:me
            left join MemberMark l on l.kind=:kind and l.target=cast(v.id as string)
            where (:category='' or v.category=:category)
            and (:q='' or locate(lower(:q),lower(coalesce(v.title,v.url)))>0)
            """ + filter + (ids.isEmpty() ? "" : " and v.id in :ids") + " group by v,w order by " + order;
        TypedQuery<Listing> data = em.createQuery(jpql, Listing.class).setParameter("kind", VIDEO_LIKE).setParameter("me", viewer)
                .setParameter("q", query.strip()).setParameter("category", category);
        if (!ids.isEmpty()) data.setParameter("ids", ids);
        int limit = ids.isEmpty() ? PAGE_SIZE : VideoPlaylist.MAX_TRACKS;
        LinkedHashMap<Integer, Card> cards = new LinkedHashMap<>();
        for (Listing listing : data.setFirstResult(page * limit).setMaxResults(limit).getResultList()) {
            VideoItem item = VideoItem.from(listing.video());
            if (item.link() != null) cards.put(item.id(), listing.card(item));
        }
        if (ids.isEmpty()) return List.copyOf(cards.values());
        // IN does not preserve playlist order. A missing or duplicate track must not add a second card.
        return ids.stream().distinct().map(cards::get).filter(Objects::nonNull).toList();
    }

    public List<String> categories() {
        return em.createQuery("select distinct v.category from RecommendedVideo v where v.category is not null order by v.category", String.class).getResultList();
    }

    public List<Analytics> analytics(int page) {
        require(page >= 0 && page <= MAX_PAGE, "잘못된 페이지입니다.");
        return em.createQuery("""
                select v, count(w), avg(w.watched), sum(case when w.finished = true then 1 else 0 end)
                from RecommendedVideo v left join VideoWatch w on w.video = v group by v order by v.id desc
                """, ViewingStats.class).setFirstResult(page * PAGE_SIZE).setMaxResults(PAGE_SIZE).getResultList()
                .stream().map(ViewingStats::report).toList();
    }
}
