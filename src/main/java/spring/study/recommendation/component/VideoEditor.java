package spring.study.recommendation.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.recommendation.dto.VideoDuration;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.recommendation.service.RecommendationService;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class VideoEditor {
    private final RecommendationService recommendations;

    public sealed interface Result permits Invalid, Preview, Status {}
    public record Invalid(String message) implements Result {}
    public record Preview(VideoItem item) implements Result {}
    public enum Status implements Result { SAVED, MISSING }

    public Result update(VideoForm draft, boolean preview) {
        Optional<VideoLink> link = VideoLink.parse(draft.url());
        String title = clean(draft.title());
        String thumbnail = clean(draft.thumbnail());
        if (link.isEmpty()) {
            return new Invalid("지원하는 HTTPS 영상 주소를 확인해 주세요. 기존 추천은 그대로 유지됩니다.");
        }
        if (title != null && title.length() > RecommendedVideo.TITLE_LIMIT) {
            return new Invalid("제목은 " + RecommendedVideo.TITLE_LIMIT + "자까지 입력할 수 있습니다.");
        }
        if (draft.category() != null && draft.category().strip().length() > 30) {
            return new Invalid("카테고리는 30자까지 입력할 수 있습니다.");
        }
        if (thumbnail != null && VideoLink.imageUrl(thumbnail).isEmpty()) {
            return new Invalid("썸네일에는 HTTPS 이미지 주소를 입력해 주세요.");
        }

        Integer duration;
        try {
            duration = VideoDuration.parse(draft.duration());
        } catch (IllegalArgumentException invalid) {
            return new Invalid("영상 길이를 0:01 이상으로 입력해 주세요. 예를 들어 3:25 또는 1:02:03처럼 적으면 됩니다.");
        }
        VideoItem item = new VideoItem(draft.id(), title, link.get(), thumbnail, 0, duration, clean(draft.category()));
        if (preview) return new Preview(item);
        return switch (recommendations.save(item)) {
            case SAVED -> Status.SAVED;
            case MISSING -> Status.MISSING;
            case DUPLICATE -> new Invalid("이미 등록한 영상입니다. 목록에서 해당 영상을 수정해 주세요.");
        };
    }

    private static String clean(String input) {
        return input == null || input.isBlank() ? null : input.strip();
    }
}
