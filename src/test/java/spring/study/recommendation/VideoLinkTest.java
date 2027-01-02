package spring.study.recommendation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import spring.study.recommendation.dto.VideoLink;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VideoLinkTest {
    @Test
    void youtubeLinkVariantsShareOnlyTheSelectedVideo() {
        VideoLink video = VideoLink.parse("https://www.youtube.com/watch?list=abc&v=M7lc1UVf-VE&autoplay=0").orElseThrow();
        assertThat(List.of("https://youtu.be/M7lc1UVf-VE?si=abc", "https://m.youtube.com/shorts/M7lc1UVf-VE",
                "https://youtube.com/live/M7lc1UVf-VE?feature=share", "https://www.youtube-nocookie.com/embed/M7lc1UVf-VE"))
                .allSatisfy(input -> assertThat(VideoLink.parse(input)).contains(video));
        assertThat(video.url()).isEqualTo("https://www.youtube.com/watch?v=M7lc1UVf-VE");
        assertThat(video.thumbnail()).isEqualTo("https://i.ytimg.com/vi/M7lc1UVf-VE/hqdefault.jpg");
        assertThat(video.playerUrl(false)).startsWith("https://www.youtube-nocookie.com/embed/M7lc1UVf-VE?")
                .doesNotContain("autoplay", "list=", "si=");
        assertThat(video.playerUrl(true)).endsWith("&autoplay=1&mute=1");
    }

    @Test
    void keepsVimeoPrivacyHash() {
        VideoLink video = VideoLink.parse("https://player.vimeo.com/video/123456?h=04abcde321&share=copy").orElseThrow();
        assertThat(video.url()).isEqualTo("https://vimeo.com/123456/04abcde321");
        assertThat(VideoLink.parse(video.url())).contains(video);
        assertThat(video.playerUrl(true)).isEqualTo(
                "https://player.vimeo.com/video/123456?h=04abcde321&dnt=1&autoplay=1&muted=1");
    }

    @Test
    void directVideoUrlsKeepQueryStringsAndNeverBecomeFrames() {
        String url = "https://cdn.example.test/v/clip.MP4?x=a%2Fb&v=1";
        VideoLink video = VideoLink.parse("  " + url + " ").orElseThrow();
        assertThat(video.url()).isEqualTo(url);
        assertThat(video.defaultTitle()).isEqualTo("clip.MP4");
        assertThat(video.playerUrl(true)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "http://cdn.example.test/clip.mp4", "//example.test/clip.mp4",
            "javascript:alert(1)", "data:text/html,video.mp4", "https://name:pass@example.test/a.mp4",
            "https://youtube.com.example.test/watch?v=M7lc1UVf-VE", "https://youtu.be/not-an-id",
            "https://www.youtube.com/playlist?list=12345678901", "https://vimeo.com/1234?h=bad#hash",
            "https://example.test/file?src=.mp4", "https://example.test/video.mp4.html", "https://example.test/x y.mp4"
    })
    void rejectsUnusableOrUnsafeLinks(String input) {
        assertThat(VideoLink.parse(input)).isEmpty();
    }
}
