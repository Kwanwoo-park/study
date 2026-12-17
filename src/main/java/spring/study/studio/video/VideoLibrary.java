package spring.study.studio.video;

import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.studio.Marks;
import java.time.*;
import java.util.*;
import static spring.study.studio.Checks.*;
import static spring.study.studio.MemberMark.Kind.VIDEO_LIKE;

@Component
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class VideoLibrary {
    private final EntityManager em;
    private final Marks marks;

    public record Card(int id, String title, String cover, String category, String duration, long views,
                       long likes, boolean liked, int elapsed, int total, boolean finished, LocalDateTime seen) {}
    public record Playlist(long id, String title, List<Integer> tracks) {}
    public record Comment(long id, String name, String body, int at, boolean removable, LocalDateTime created) {}
    public record Analytics(int id, String title, long viewers, long averageSeconds, long completion) {}
    public record Progress(int elapsed, int duration, int watched, boolean finished) {}

    private RecommendedVideo video(int id) { return found(em.find(RecommendedVideo.class, id)); }

    public List<Card> catalog(Member viewer, String mode, String query, String category, int page, List<Integer> ids) {
        require(page >= 0 && page <= 100000 && query.length() <= 120 && category.length() <= 30, "검색 조건을 확인해 주세요.");
        require(ids.size() <= 100, "영상을 100개까지 선택해 주세요.");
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
        var data = em.createQuery(jpql, Object[].class).setParameter("kind", VIDEO_LIKE).setParameter("me", viewer)
                .setParameter("q", query.strip()).setParameter("category", category);
        if (!ids.isEmpty()) data.setParameter("ids", ids);
        int limit = ids.isEmpty() ? 24 : 100;
        var result = new ArrayList<Card>();
        for (Object[] row : data.setFirstResult(page * limit).setMaxResults(limit).getResultList()) {
            var item = VideoItem.from((RecommendedVideo) row[0]);
            if (item.link() == null) continue;
            var watch = (VideoWatch) row[1];
            result.add(new Card(item.id(), item.displayTitle(), item.cover(), item.category(), item.duration(), item.viewCount(),
                    (long)row[2], (int)row[3] == 1, watch == null ? 0 : watch.elapsed,
                    item.durationSeconds() != null ? item.durationSeconds() : watch == null ? 0 : watch.duration,
                    watch != null && watch.finished, watch == null ? null : watch.lastSeen));
        }
        if (!ids.isEmpty()) result.sort(Comparator.comparingInt(card -> ids.indexOf(card.id())));
        return result;
    }

    public List<String> categories() {
        return em.createQuery("select distinct v.category from RecommendedVideo v where v.category is not null order by v.category", String.class).getResultList();
    }

    @Transactional
    public void progress(Member viewer, int id, Progress update) {
        require(update.elapsed >= 0 && update.elapsed < 3600000 && update.duration >= 0 && update.duration < 3600000
                && update.watched >= 0 && update.watched <= 60, "재생 시간을 확인해 주세요.");
        marks.lock(viewer);
        var video = video(id);
        var watch = em.createQuery("from VideoWatch where owner=:me and video=:v", VideoWatch.class)
                .setParameter("me",viewer).setParameter("v",video).getResultStream().findFirst().orElse(null);
        if (watch == null) {
            watch = new VideoWatch();
            watch.owner = viewer;
            watch.video = video;
            em.persist(watch);
        }
        int total = video.getDurationSeconds() == null ? update.duration : video.getDurationSeconds();
        if (total > 0) watch.duration = total;
        watch.elapsed = watch.duration > 0 ? Math.min(update.elapsed, watch.duration) : update.elapsed;
        watch.watched += update.watched;
        watch.finished = update.finished || (watch.duration > 0 && watch.elapsed >= watch.duration);
        watch.lastSeen = LocalDateTime.now();
    }

    @Transactional
    public void forget(Member viewer, Integer id) {
        marks.lock(viewer);
        var delete = em.createQuery("delete VideoWatch w where w.owner=:me" + (id == null ? "" : " and w.video.id=:id"));
        if (id != null) delete.setParameter("id",id);
        delete.setParameter("me",viewer).executeUpdate();
    }

    @Transactional
    public void like(Member viewer, int id, boolean liked) {
        video(id);
        marks.set(viewer, VIDEO_LIKE, String.valueOf(id), liked ? "♥" : null);
    }

    public List<Comment> comments(Member me, int id, int page) {
        require(page >= 0 && page <= 100000, "잘못된 페이지입니다.");
        return em.createQuery("from VideoComment c join fetch c.owner where c.video.id=:id order by c.id desc", VideoComment.class)
                .setParameter("id",id).setFirstResult(page*30).setMaxResults(30).getResultList().stream()
                .map(c -> new Comment(c.id,c.owner.getName(),c.body,c.atSecond,canRemove(me,c),c.createdAt)).toList();
    }

    private boolean canRemove(Member me, VideoComment comment) {
        return me.getRole() == Role.ADMIN || comment.owner.getId().equals(me.getId());
    }

    @Transactional
    public void comment(Member viewer, int id, int at, String body) {
        var c = new VideoComment();
        c.video = video(id);
        require(at >= 0 && at < 3600000 && (c.video.getDurationSeconds() == null || at <= c.video.getDurationSeconds()), "영상 시점을 확인해 주세요.");
        c.owner = viewer;
        c.body = text(body,500);
        c.atSecond = at;
        c.createdAt = LocalDateTime.now();
        em.persist(c);
    }

    @Transactional
    public void deleteComment(Member me, long id) {
        var comment = found(em.find(VideoComment.class,id));
        allowed(canRemove(me,comment));
        em.remove(comment);
    }

    private Playlist dto(VideoPlaylist p) { return new Playlist(p.id,p.title,List.copyOf(p.tracks)); }

    public List<Playlist> playlists(Member me) {
        return em.createQuery("select distinct p from VideoPlaylist p left join fetch p.tracks where p.owner=:me order by p.id desc", VideoPlaylist.class)
                .setParameter("me",me).getResultList().stream().map(this::dto).toList();
    }

    @Transactional
    public Playlist playlist(Member me, Long id, String name, List<Integer> tracks) {
        marks.lock(me);
        var p = id == null ? new VideoPlaylist() : found(em.find(VideoPlaylist.class,id));
        if (id != null) allowed(p.owner.getId().equals(me.getId()));
        p.owner = me;
        p.title = text(name,60);
        require(tracks != null && tracks.size() <= 100 && tracks.stream().noneMatch(Objects::isNull) && new HashSet<>(tracks).size()==tracks.size(), "한 목록에는 서로 다른 영상 100개까지 담을 수 있습니다.");
        var present = tracks.isEmpty() ? Set.<Integer>of() : new HashSet<>(em.createQuery("select id from RecommendedVideo where id in :ids",Integer.class)
                .setParameter("ids",tracks).getResultList());
        p.tracks.clear();
        tracks.stream().filter(present::contains).forEach(p.tracks::add);
        if (id == null) em.persist(p);
        return dto(p);
    }

    @Transactional
    public void deleteList(Member me, long id) {
        var p = found(em.find(VideoPlaylist.class,id));
        allowed(p.owner.getId().equals(me.getId()));
        em.remove(p);
    }

    public List<Analytics> analytics(int page) {
        require(page>=0 && page<=100000, "잘못된 페이지입니다.");
        return em.createQuery("""
                select v, count(w), coalesce(avg(w.watched),0), sum(case when w.finished=true then 1 else 0 end)
                from RecommendedVideo v left join VideoWatch w on w.video=v group by v order by v.id desc
                """,Object[].class).setFirstResult(page*24).setMaxResults(24).getResultList().stream().map(row -> {
                    var item = VideoItem.from((RecommendedVideo)row[0]);
                    long count = (long)row[1];
                    return new Analytics(item.id(),item.displayTitle(),count,Math.round(((Number)row[2]).doubleValue()),
                            count==0 ? 0 : Math.round(100.0*(long)row[3]/count));
                }).toList();
    }

    public String shareText(int id, int at) {
        var item = VideoItem.from(video(id));
        require(at>=0 && at<3600000 && item.link()!=null, "영상 시점을 확인해 주세요.");
        var title = item.displayTitle();
        return "▶ " + title.substring(0, Math.min(120,title.length())).replaceAll("\\s+", " ") + "\n/recommendation?id=" + id + "&t=" + at;
    }
}
