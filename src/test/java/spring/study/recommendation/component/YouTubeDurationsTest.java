package spring.study.recommendation.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.dto.VideoLink;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class YouTubeDurationsTest {
    @Test
    void onlyFetchesMissingYouTubeLengthsOnceIncludingUnavailableItems() {
        YouTubeDurations lookup = spy(new YouTubeDurations(new ObjectMapper(), "test"));
        PageImpl<VideoItem> page = new PageImpl<>(List.of(
                video(1, "https://youtu.be/aaaaaaaaaaa", 90),
                video(2, "https://youtube.com/shorts/bbbbbbbbbbb", null),
                video(3, "https://youtu.be/ccccccccccc", null),
                video(4, "https://vimeo.com/1234", null)));
        List<String> ids = List.of("bbbbbbbbbbb", "ccccccccccc");
        doReturn(Map.of("bbbbbbbbbbb", 3602)).when(lookup).fetch(anyList());
        for (int i = 0; i < 2; i++) {
            assertThat(lookup.fill(page)).extracting(VideoItem::duration).containsExactly("1:30", "1:00:02", "", "");
        }
        verify(lookup).fetch(ids);
    }

    @Test
    void ignoresLiveStreamsAndInvalidDurationsWithinABatch() throws Exception {
        YouTubeDurations lookup = new YouTubeDurations(new ObjectMapper(), "test");
        Map<String, Integer> seconds = lookup.parse("""
                {"items":[
                  {"id":"first","snippet":{"liveBroadcastContent":"none"},"contentDetails":{"duration":"PT1H2M3S"}},
                  {"id":"live","snippet":{"liveBroadcastContent":"live"},"contentDetails":{"duration":"PT1H"}},
                  {"id":"empty","snippet":{"liveBroadcastContent":"none"},"contentDetails":{"duration":"PT0S"}},
                  {"id":"invalid","snippet":{"liveBroadcastContent":"none"},"contentDetails":{"duration":"unknown"}},
                  {"id":"last","snippet":{"liveBroadcastContent":"none"},"contentDetails":{"duration":"PT5S"}}
                ]}
                """);
        assertThat(seconds).isEqualTo(Map.of("first", 3723, "last", 5));
    }

    private VideoItem video(int id, String url, Integer seconds) {
        return new VideoItem(id, "영상", VideoLink.parse(url).orElseThrow(), null, 0, seconds);
    }
}
