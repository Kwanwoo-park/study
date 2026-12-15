package spring.study.recommendation.dto;

public record VideoForm(Integer id, String title, String url, String thumbnail) {
    public static VideoForm from(VideoItem item) {
        return new VideoForm(item.id(), item.title(), item.link() == null ? "" : item.link().url(), item.thumbnail());
    }
}
