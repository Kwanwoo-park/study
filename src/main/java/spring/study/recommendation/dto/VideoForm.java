package spring.study.recommendation.dto;

public record VideoForm(Integer id, String title, String url, String thumbnail, String duration, String category) {
    public static VideoForm from(VideoItem item) {
        return new VideoForm(item.id(), item.title(), item.link() == null ? "" : item.link().url(), item.thumbnail(), item.duration(), item.category());
    }
}
