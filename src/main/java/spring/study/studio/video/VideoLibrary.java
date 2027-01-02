package spring.study.studio.video;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.recommendation.dto.VideoDuration;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.studio.Marks;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;
import static spring.study.studio.MemberMark.Kind.VIDEO_LIKE;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VideoLibrary {
    private static final int COMMENT_PAGE_SIZE = 30;
    private final EntityManager em;
    private final Marks marks;

    public record Playlist(long id, String title, List<Integer> tracks) {}
    public record Comment(long id, String name, String body, int at, boolean removable, LocalDateTime created) {}
    public record Progress(int elapsed, int duration, int watched, boolean finished) {}

    private RecommendedVideo video(int id) { return found(em.find(RecommendedVideo.class, id)); }

    @Transactional
    public void progress(Member viewer, int id, Progress update) {
        require(update.elapsed >= 0 && update.elapsed <= VideoDuration.MAX_SECONDS && update.duration >= 0 && update.duration <= VideoDuration.MAX_SECONDS
                && update.watched >= 0 && update.watched <= 60, "재생 시간을 확인해 주세요.");
        marks.lock(viewer);
        RecommendedVideo video = video(id);
        VideoWatch watch = em.createQuery("from VideoWatch where owner=:me and video=:v", VideoWatch.class)
                .setParameter("me", viewer).setParameter("v", video).getSingleResultOrNull();
        if (watch == null) watch = new VideoWatch(viewer, video);
        watch.recordProgress(update.elapsed, update.duration, update.watched, update.finished);
        if (watch.id == null) em.persist(watch);
    }

    @Transactional
    public void forget(Member viewer, Integer id) {
        marks.lock(viewer);
        Query delete = em.createQuery("delete VideoWatch w where w.owner=:me" + (id == null ? "" : " and w.video.id=:id"));
        if (id != null) delete.setParameter("id", id);
        delete.setParameter("me", viewer).executeUpdate();
    }

    @Transactional
    public void like(Member viewer, int id, boolean liked) {
        video(id);
        marks.set(viewer, VIDEO_LIKE, String.valueOf(id), liked ? "♥" : null);
    }

    public List<Comment> comments(Member me, int id, int page) {
        require(page >= 0 && page <= VideoCatalog.MAX_PAGE, "잘못된 페이지입니다.");
        return em.createQuery("from VideoComment c join fetch c.owner where c.video.id=:id order by c.id desc", VideoComment.class)
                .setParameter("id", id).setFirstResult(page * COMMENT_PAGE_SIZE).setMaxResults(COMMENT_PAGE_SIZE).getResultList().stream()
                .map(c -> new Comment(c.id, c.owner.getName(), c.body, c.atSecond, canRemove(me, c), c.createdAt)).toList();
    }

    private boolean canRemove(Member me, VideoComment comment) {
        return me.getRole() == Role.ADMIN || comment.owner.getId().equals(me.getId());
    }

    @Transactional
    public void comment(Member viewer, int id, int at, String body) {
        VideoComment c = new VideoComment();
        c.video = video(id);
        require(at >= 0 && at <= VideoDuration.MAX_SECONDS && (c.video.getDurationSeconds() == null || at <= c.video.getDurationSeconds()), "영상 시점을 확인해 주세요.");
        c.owner = viewer;
        c.body = text(body, 500);
        c.atSecond = at;
        c.createdAt = LocalDateTime.now();
        em.persist(c);
    }

    @Transactional
    public void deleteComment(Member me, long id) {
        VideoComment comment = found(em.find(VideoComment.class, id));
        allowed(canRemove(me, comment));
        em.remove(comment);
    }

    private Playlist dto(VideoPlaylist p) { return new Playlist(p.id, p.title, List.copyOf(p.tracks)); }

    public List<Playlist> playlists(Member me) {
        return em.createQuery("select distinct p from VideoPlaylist p left join fetch p.tracks where p.owner=:me order by p.id desc", VideoPlaylist.class)
                .setParameter("me", me).getResultList().stream().map(this::dto).toList();
    }

    @Transactional
    public Playlist playlist(Member me, Long id, String name, List<Integer> tracks) {
        marks.lock(me);
        VideoPlaylist p = id == null ? new VideoPlaylist() : found(em.find(VideoPlaylist.class, id));
        if (id != null) allowed(p.owner.getId().equals(me.getId()));
        p.owner = me;
        p.title = text(name, 60);
        require(tracks != null && tracks.size() <= VideoPlaylist.MAX_TRACKS && tracks.stream().noneMatch(Objects::isNull) && new HashSet<>(tracks).size() == tracks.size(), "한 목록에는 서로 다른 영상 100개까지 담을 수 있습니다.");
        Set<Integer> present = tracks.isEmpty() ? Set.of() : new HashSet<>(
                em.createQuery("select id from RecommendedVideo where id in :ids", Integer.class)
                        .setParameter("ids", tracks).getResultList());
        p.tracks.clear();
        tracks.stream().filter(present::contains).forEach(p.tracks::add);
        if (id == null) em.persist(p);
        return dto(p);
    }

    @Transactional
    public void deleteList(Member me, long id) {
        VideoPlaylist p = found(em.find(VideoPlaylist.class, id));
        allowed(p.owner.getId().equals(me.getId()));
        em.remove(p);
    }

    public String shareText(int id, int at) {
        return VideoReference.at(VideoItem.from(video(id)), at).shareText();
    }
}
