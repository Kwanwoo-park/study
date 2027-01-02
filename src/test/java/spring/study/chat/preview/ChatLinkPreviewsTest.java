package spring.study.chat.preview;

import org.junit.jupiter.api.Test;
import spring.study.chat.dto.ChatSearchResult;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ChatLinkPreviewsTest {
    private final PublicLinkClient http = mock(PublicLinkClient.class);

    @Test
    void sharesOneFetchAcrossMessagesWithoutSharingMessageIdsOrLoadingForeignImagesInTheBrowser() {
        URI page = URI.create("https://www.example.org/news");
        URI image = URI.create("https://cdn.example.org/cover.png");
        String html = "<meta property='og:title' content='소식'><meta property='og:image' content='/cover.png'>";
        String pixel = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
        when(http.fetch(page, false)).thenReturn(Optional.of(new PublicLinkClient.Resource(
                URI.create("https://cdn.example.org/item"), "text/html", html.getBytes(StandardCharsets.UTF_8))));
        when(http.fetch(image, true)).thenReturn(Optional.of(new PublicLinkClient.Resource(
                image, "image/png", Base64.getDecoder().decode(pixel))));
        try (var previews = new ChatLinkPreviews(http)) {
            var rows = List.of(message("a", "읽어 봐 www.example.org/news! https://another.org"),
                    message("b", "https://www.example.org/news#heading"));
            assertThat(previews.lookup(rows)).extracting(ChatLinkPreviews.Preview::id).containsExactly("a", "b");
            assertThat(previews.lookup(List.of(message("c", page.toString()))))
                    .containsExactly(new ChatLinkPreviews.Preview("c", page.toString(), "소식", "", "data:image/png;base64," + pixel));
            verify(http).fetch(page, false);
            verify(http).fetch(image, true);
            verifyNoMoreInteractions(http);
        }
    }

    @Test
    void malformedLinksOrUnavailablePagesDoNotBreakOtherPreviewsAndHtmlCannotBecomeAnImage() {
        var page = URI.create("https://example.org/post");
        var unavailable = URI.create("https://example.org/missing");
        var image = URI.create("https://example.org/photo");
        String html = "<title>내용</title><meta property='og:image' content='/photo'>";
        when(http.fetch(page, false)).thenReturn(Optional.of(new PublicLinkClient.Resource(page,
                "text/html", html.getBytes(StandardCharsets.UTF_8))));
        when(http.fetch(image, true)).thenReturn(Optional.of(new PublicLinkClient.Resource(image,
                "image/png", "<svg onload='alert(1)'/>".getBytes(StandardCharsets.UTF_8))));
        when(http.fetch(unavailable, false)).thenReturn(Optional.empty());
        try (var previews = new ChatLinkPreviews(http)) {
            assertThat(previews.lookup(List.of(message("a", "https://user@example.org"),
                    message("b", "file:///local xwww.example.org https://example.org\\foo"),
                    message("c", unavailable.toString()), message("d", page.toString()))))
                    .containsExactly(new ChatLinkPreviews.Preview("d", page.toString(), "내용", "", null));
            assertThat(previews.lookup(List.of(message("e", unavailable.toString())))).isEmpty();
            verify(http).fetch(unavailable, false);
            verify(http).fetch(page, false);
            verify(http).fetch(image, true);
            verifyNoMoreInteractions(http);
        }
    }

    @Test
    void keepsPageTextWhenTheImageTimesOut() {
        URI page = URI.create("https://example.org/story");
        String html = "<title>기사 제목</title><meta name=description content=요약><meta property=og:image content=/slow.png>";
        when(http.fetch(page, false)).thenReturn(Optional.of(new PublicLinkClient.Resource(
                page, "text/html", html.getBytes(StandardCharsets.UTF_8))));
        when(http.fetch(page.resolve("/slow.png"), true)).thenThrow(new java.util.concurrent.CompletionException(
                new java.util.concurrent.TimeoutException()));
        try (var previews = new ChatLinkPreviews(http)) {
            assertThat(previews.lookup(List.of(message("slow", page.toString()))))
                    .containsExactly(new ChatLinkPreviews.Preview("slow", page.toString(), "기사 제목", "요약", null));
        }
    }

    private ChatSearchResult message(String id, String text) {
        return new ChatSearchResult(id, text, null);
    }
}
