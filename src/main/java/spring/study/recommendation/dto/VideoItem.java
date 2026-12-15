package spring.study.recommendation.dto;

import spring.study.recommendation.entity.RecommendedVideo;

public record VideoItem(Integer id, String title, VideoLink link, String thumbnail, long viewCount) {
    public VideoItem(Integer id, String title, VideoLink link, String thumbnail) {
        this(id, title, link, thumbnail, 0);
    }

    public static VideoItem from(RecommendedVideo video) {
        var link = VideoLink.parse(video.getUrl()).orElse(null);
        String thumbnail = VideoLink.imageUrl(video.getThumbnail()).orElse(null);
        return new VideoItem(video.getId(), video.getTitle(), link, thumbnail, video.getViewCount());
    }

    public String displayTitle() {
        if (title != null && !title.isBlank()) return title;
        return link == null ? "주소를 확인해 주세요" : link.defaultTitle();
    }

    public String cover() {
        if (thumbnail != null) return thumbnail;
        return link == null ? null : link.thumbnail();
    }
}
