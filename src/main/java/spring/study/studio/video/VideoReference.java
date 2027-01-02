package spring.study.studio.video;

import spring.study.recommendation.dto.VideoDuration;
import spring.study.recommendation.dto.VideoItem;

import static spring.study.common.web.RequestChecks.require;

public record VideoReference(String title, String url) {
    static VideoReference at(VideoItem item, int seconds) {
        require(seconds >= 0 && seconds <= VideoDuration.MAX_SECONDS && item.link() != null, "영상 시점을 확인해 주세요.");
        String title = item.displayTitle();
        return new VideoReference(title.substring(0, Math.min(120, title.length())),
                "/recommendation?id=" + item.id() + "&t=" + seconds);
    }

    public String shareText() {
        return "▶ " + title.replaceAll("\\s+", " ") + "\n" + url;
    }
}
