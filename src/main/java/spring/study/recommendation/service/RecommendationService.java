package spring.study.recommendation.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.recommendation.repository.RecommendedVideoRepository;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RecommendationService {
    private static final int PAGE_SIZE = 12;
    private static final Duration VIEW_WINDOW = Duration.ofSeconds(30);
    private final RecommendedVideoRepository videos;
    private final RedisTemplate<String, String> redisTemplate;

    public enum SaveResult { SAVED, DUPLICATE, MISSING }

    public Page<VideoItem> list(int page) {
        int index = Math.max(0, Math.min(page, Integer.MAX_VALUE / PAGE_SIZE));
        var result = videos.findAllByOrderByIdDesc(PageRequest.of(index, PAGE_SIZE));
        if (index > 0 && result.isEmpty()) {
            int last = Math.max(0, result.getTotalPages() - 1);
            result = videos.findAllByOrderByIdDesc(PageRequest.of(last, PAGE_SIZE));
        }
        return result.map(VideoItem::from);
    }

    public Page<VideoItem> saved(long memberId, int page) {
        var result = videos.saved(memberId, PageRequest.of(Math.max(0, Math.min(page, Integer.MAX_VALUE / PAGE_SIZE)), PAGE_SIZE));
        if (page > 0 && result.isEmpty()) {
            result = videos.saved(memberId, PageRequest.of(Math.max(0, result.getTotalPages() - 1), PAGE_SIZE));
        }
        return result.map(VideoItem::from);
    }

    public java.util.List<Integer> savedIds(long memberId, java.util.List<Integer> ids) {
        return ids.isEmpty() ? java.util.List.of() : videos.savedIds(memberId, ids);
    }

    @Transactional
    public boolean setSaved(long memberId, int id, boolean saved) {
        if (videos.findForUpdateById(id).isEmpty()) return false;
        if (!saved) videos.forget(memberId, id);
        else if (videos.savedIds(memberId, java.util.List.of(id)).isEmpty()) videos.remember(memberId, id);
        return true;
    }

    public Optional<VideoItem> find(int id) {
        return videos.findById(id).map(VideoItem::from);
    }

    public Optional<VideoItem> findSaved(long memberId, int id) {
        return videos.findSaved(memberId, id).map(VideoItem::from);
    }

    @Transactional
    public Optional<Long> recordView(int id, long memberId) {
        if (firstView(id, memberId) && videos.incrementViews(id) == 0) return Optional.empty();
        return videos.views(id);
    }

    private boolean firstView(int id, long memberId) {
        String key = "recommendation:view:" + id + ":" + memberId;
        try {
            return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key, "1", VIEW_WINDOW));
        } catch (DataAccessException unavailable) {
            // The player still sends only one event per page if Redis is unavailable.
            return true;
        }
    }

    @Transactional
    public SaveResult save(VideoItem item) {
        String url = item.link().url();
        // MySQL may ignore case in a URL comparison, but video IDs are case-sensitive.
        boolean duplicate = videos.findByUrl(url).stream().anyMatch(other ->
                other.getUrl().equals(url) && !Objects.equals(other.getId(), item.id()));
        if (duplicate) return SaveResult.DUPLICATE;

        if (item.id() == null) {
            videos.save(new RecommendedVideo(url, item.title(), item.thumbnail(), item.durationSeconds(), item.category()));
        } else {
            var existing = videos.findById(item.id());
            if (existing.isEmpty()) return SaveResult.MISSING;
            existing.get().update(url, item.title(), item.thumbnail(), item.durationSeconds(), item.category());
        }
        return SaveResult.SAVED;
    }

    @Transactional
    public boolean remove(int id) {
        var selected = videos.findById(id);
        selected.ifPresent(videos::delete);
        return selected.isPresent();
    }
}
