package spring.study.recommendation.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import spring.study.recommendation.dto.VideoDuration;
import spring.study.recommendation.dto.VideoItem;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Optional lookup for older recommendations. One request covers the entire page. */
@Component
@ConditionalOnProperty(name = "recommendation.youtube-api-key")
public class YouTubeDurations {
    private static final String ENDPOINT = "https://www.googleapis.com/youtube/v3/videos"
            + "?part=contentDetails,snippet&fields=items(id,contentDetails/duration,snippet/liveBroadcastContent)&id=";
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper json;
    private final String apiKey;
    private final Map<String, Entry> cache = new LinkedHashMap<>();
    private record Entry(Integer seconds, Instant expires) {}

    public YouTubeDurations(ObjectMapper json, @Value("${recommendation.youtube-api-key}") String apiKey) {
        this.json = json;
        this.apiKey = apiKey.strip();
    }

    public Page<VideoItem> fill(Page<VideoItem> videos) {
        if (apiKey.isEmpty()) return videos;
        List<String> ids = videos.stream().filter(item -> item.durationSeconds() == null && item.link() != null)
                .map(item -> item.link().youtubeId()).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return videos;
        Map<String, Integer> durations = resolve(ids);
        return videos.map(item -> {
            if (item.durationSeconds() != null || item.link() == null) return item;
            Integer seconds = durations.get(item.link().youtubeId());
            return seconds == null ? item : new VideoItem(item.id(), item.title(), item.link(), item.thumbnail(), item.viewCount(), seconds, item.category());
        });
    }

    private Map<String, Integer> resolve(List<String> ids) {
        Instant now = Instant.now();
        HashMap<String, Integer> result = new HashMap<>();
        ArrayList<String> missing = new ArrayList<>();
        synchronized (cache) {
            for (String id : ids) {
                Entry entry = cache.get(id);
                if (entry == null || !entry.expires().isAfter(now)) {
                    // Reserve the lookup and briefly cache unavailable videos.
                    cache.put(id, new Entry(null, now.plus(Duration.ofMinutes(10))));
                    missing.add(id);
                } else if (entry.seconds() != null) {
                    result.put(id, entry.seconds());
                }
            }
        }
        if (missing.isEmpty()) return result;
        Map<String, Integer> found = fetch(missing);
        synchronized (cache) {
            found.forEach((id, seconds) -> cache.put(id, new Entry(seconds, now.plus(Duration.ofHours(12)))));
            while (cache.size() > 1024) cache.remove(cache.keySet().iterator().next());
        }
        result.putAll(found);
        return result;
    }

    Map<String, Integer> fetch(List<String> ids) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT + String.join(",", ids)))
                    .timeout(Duration.ofMillis(1500)).header("X-Goog-Api-Key", apiKey).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) return parse(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalArgumentException unavailable) {
            // A provider outage must not prevent users from opening the catalog.
        }
        return Map.of();
    }

    Map<String, Integer> parse(String body) throws IOException {
        HashMap<String, Integer> durations = new HashMap<>();
        JsonNode root = json.readTree(body);
        if (root == null) return durations;
        for (JsonNode item : root.path("items")) {
            if (!"none".equals(item.path("snippet").path("liveBroadcastContent").asText())) continue;
            try {
                long seconds = Duration.parse(item.path("contentDetails").path("duration").asText()).getSeconds();
                if (seconds > 0 && seconds <= VideoDuration.MAX_SECONDS) durations.put(item.path("id").asText(), (int) seconds);
            } catch (DateTimeParseException invalid) {
                // Keep the other items in the same batch.
            }
        }
        return durations;
    }
}
