package spring.study.chat.preview;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import spring.study.chat.dto.ChatSearchResult;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ChatLinkPreviews implements AutoCloseable {
    public record Preview(String id, String url, String title, String description, String image) {}

    private record Page(String title, String description, String image) {}
    private record Entry(CompletableFuture<Page> value, long created) {}
    private static final Page EMPTY = new Page("", "", null);
    private static final int MAX_ENTRIES = 64;
    private static final long CACHE_TTL = Duration.ofMinutes(15).toNanos();
    private static final long FAILURE_TTL = Duration.ofMinutes(1).toNanos();

    private final PublicLinkClient client;
    private final Map<URI, Entry> cache = new LinkedHashMap<>(MAX_ENTRIES, 0.75f, true);
    // Bound both outbound connections and the number of servlet threads waiting for slow destinations.
    private final Semaphore readers = new Semaphore(12);
    private final ExecutorService workers = new ThreadPoolExecutor(8, 8, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> {
                Thread thread = new Thread(task, "chat-link-preview");
                thread.setDaemon(true);
                return thread;
            });

    public ChatLinkPreviews(PublicLinkClient client) {
        this.client = client;
    }

    public List<Preview> lookup(List<ChatSearchResult> sources) {
        if (sources.isEmpty() || !readers.tryAcquire()) return List.of();
        try {
            var pending = new ArrayList<CompletableFuture<Preview>>();
            for (var source : sources) {
                MessageLink.first(source.text()).ifPresent(uri ->
                        pending.add(page(uri).thenApply(data -> new Preview(source.id(), uri.toString(),
                                data.title(), data.description(), data.image()))));
            }
            CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).join();
            return pending.stream().map(CompletableFuture::join)
                    .filter(p -> !p.title().isEmpty() || !p.description().isEmpty() || p.image() != null)
                    .toList();
        } finally {
            readers.release();
        }
    }

    // Concurrent viewers share the same lookup, but each request checks message visibility before cache access.
    private synchronized CompletableFuture<Page> page(URI uri) {
        long now = System.nanoTime();
        Entry cached = cache.get(uri);
        if (cached != null) {
            long ttl = cached.value().getNow(null) == EMPTY ? FAILURE_TTL : CACHE_TTL;
            if (now - cached.created() < ttl) return cached.value();
        }

        // The image is optional. Keep the parsed text even if its host outlasts the request budget.
        var text = new AtomicReference<>(EMPTY);
        CompletableFuture<Page> task;
        try {
            task = CompletableFuture.supplyAsync(() -> load(uri, text), workers)
                    .orTimeout(4, TimeUnit.SECONDS)
                    .exceptionally(failure -> text.get());
        } catch (RejectedExecutionException busy) {
            return CompletableFuture.completedFuture(EMPTY);
        }
        cache.put(uri, new Entry(task, now));
        if (cache.size() > MAX_ENTRIES) cache.remove(cache.keySet().iterator().next());
        return task;
    }

    private Page load(URI uri, AtomicReference<Page> text) {
        var resource = client.fetch(uri, false);
        if (resource.isEmpty()) return EMPTY;
        var html = resource.get();
        try {
            var metadata = LinkMetadata.parse(html.uri(), html.contentType(), html.body());
            if (!metadata.title().isEmpty() || !metadata.description().isEmpty()) {
                text.set(new Page(metadata.title(), metadata.description(), null));
            }
            if (metadata.image() == null) return text.get();
            return client.fetch(metadata.image(), true).map(ChatLinkPreviews::thumbnail)
                    .map(image -> new Page(metadata.title(), metadata.description(), image)).orElse(text.get());
        } catch (IOException invalidHtml) {
            return EMPTY;
        }
    }

    // Only inline recognised raster formats. Never put an external image URL into the recipient's browser.
    private static String thumbnail(PublicLinkClient.Resource file) {
        byte[] bytes = file.body();
        if (bytes.length < 12) return null;
        String header = new String(bytes, 0, 12, StandardCharsets.ISO_8859_1);
        String type;
        if (header.startsWith("\u00ff\u00d8\u00ff")) type = "image/jpeg";
        else if (header.startsWith("\u0089PNG\r\n\u001a\n")) type = "image/png";
        else if (header.startsWith("GIF87a") || header.startsWith("GIF89a")) type = "image/gif";
        else if (header.startsWith("RIFF") && header.startsWith("WEBP", 8)) type = "image/webp";
        else return null;
        if (!type.equalsIgnoreCase(file.contentType().split(";", 2)[0].strip())) return null;
        return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    @PreDestroy
    @Override
    public void close() {
        workers.shutdownNow();
    }
}
