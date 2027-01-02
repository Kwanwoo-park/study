package spring.study.chat.preview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class LinkMetadataTest {
    private static final URI PAGE = URI.create("https://example.org/redirected/articles/42?ref=chat");
    private static final Charset KOREAN = Charset.forName("EUC-KR");

    @Test
    void prefersOpenGraphAndResolvesTheImageAgainstTheFinalPage() throws IOException {
        String html = """
                <meta charset="utf-8">
                <base href="https://other.example/">
                <title>문서 제목</title>
                <meta name="description" content="본문 설명">
                <meta name="twitter:title" content="다른 제목">
                <meta name="twitter:image" content="/other.png">
                <meta property="OG:TITLE" content="  봄 &amp; 여름  ">
                <meta content="서울&nbsp; 여행&#10;기록" property="og:description">
                <meta property="og:image" content="../photos/cover.jpg?w=360&amp;h=200">
                """;
        LinkMetadata metadata = LinkMetadata.parse(PAGE, "text/html; Charset=\"EUC-KR\"", html.getBytes(KOREAN));

        assertThat(metadata).isEqualTo(new LinkMetadata("봄 & 여름", "서울 여행 기록",
                URI.create("https://example.org/redirected/photos/cover.jpg?w=360&h=200")));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"text/html", "text/html; charset=invalid-charset"})
    void detectsDeclaredCharsetAndUsesTwitterWhenOpenGraphIsUnusable(String type) throws IOException {
        String html = """
                <meta charset="euc-kr">
                <title>문서 제목</title>
                <meta property="og:title" content=" &#x202e;&nbsp; ">
                <meta name="twitter:title" content="한글 제목">
                <meta property="twitter:description" content="한글 설명">
                <meta property="og:image" content="javascript:void(0)">
                <meta name="twitter:image:src" content="//cdn.example.org/photo.jpg">
                """;
        assertThat(LinkMetadata.parse(PAGE, type, html.getBytes(KOREAN)))
                .isEqualTo(new LinkMetadata("한글 제목", "한글 설명", URI.create("https://cdn.example.org/photo.jpg")));
    }

    @Test
    void cleansAndBoundsPlainHtmlMetadataWithoutSplittingSurrogatePairs() throws IOException {
        String html = """
                <title>  소식 &amp; 안내 </title>
                <meta name="description" content="첫째&#x202e;&#x7; 줄
                 둘째&#9;줄">
                """;
        assertThat(parse(html)).isEqualTo(new LinkMetadata("소식 & 안내", "첫째 줄 둘째 줄", null));

        String title = "가".repeat(119);
        String description = "나".repeat(298) + "🌸";
        assertThat(parse("<title>" + title + "🌸</title><meta name=description content='" + description + "더보기'>"))
                .isEqualTo(new LinkMetadata(title, description, null));
    }

    @Test
    void rejectsAllUnusableImageCandidatesWithoutInventingMissingText() throws IOException {
        String html = """
                <meta property="og:image" content="">
                <meta property="og:image" content="#cover">
                <meta property="og:image" content="data:image/png;base64,AAAA">
                <meta property="og:image" content="file:///cover.png">
                <meta property="og:image" content="https://user@example.org/image">
                <meta property="og:image" content="https://[broken">
                <meta property="og:image" content="https://cdn.example.org/%zz">
                """;
        assertThat(parse(html)).isEqualTo(new LinkMetadata("", "", null));
    }

    @Test
    void skipsAnOversizedResolvedUrlAndKeepsTheNextUsableImage() throws IOException {
        String html = "<meta property='og:image' content='" + "a".repeat(2040) + "'>"
                + "<meta property='og:image' content='/cover.png'>";
        assertThat(parse(html).image()).isEqualTo(URI.create("https://example.org/cover.png"));
    }

    private static LinkMetadata parse(String html) throws IOException {
        return LinkMetadata.parse(PAGE, "text/html", html.getBytes(StandardCharsets.UTF_8));
    }
}
