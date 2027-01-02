package spring.study.chat.preview;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.http.MediaType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

record LinkMetadata(String title, String description, URI image) {
    private static final int TITLE_LIMIT = 120;
    private static final int DESCRIPTION_LIMIT = 300;
    private static final int IMAGE_URL_LIMIT = 2048;
    private static final Pattern SPACE = Pattern.compile("(?U)\\s+");
    // Retain whitespace and joiners used by scripts and emoji, but drop invisible direction overrides.
    private static final Pattern CONTROLS = Pattern.compile("[\\p{Cc}\\p{Cf}&&[^\\s\\u200c\\u200d]]");

    static LinkMetadata parse(URI finalUri, String contentType, byte[] body) throws IOException {
        var document = Jsoup.parse(new ByteArrayInputStream(body), charset(contentType), finalUri.toString());
        var tags = document.select("meta[content]");
        String title = values(tags, "og:title", "twitter:title")
                .map(value -> clean(value, TITLE_LIMIT)).filter(value -> !value.isEmpty())
                .findFirst().orElseGet(() -> clean(document.title(), TITLE_LIMIT));
        String description = values(tags, "og:description", "twitter:description", "description")
                .map(value -> clean(value, DESCRIPTION_LIMIT)).filter(value -> !value.isEmpty())
                .findFirst().orElse("");
        URI image = values(tags, "og:image", "og:image:secure_url", "og:image:url", "twitter:image", "twitter:image:src")
                .map(value -> imageUri(finalUri, value.strip())).filter(Objects::nonNull)
                .findFirst().orElse(null);
        return new LinkMetadata(title, description, image);
    }

    private static String charset(String contentType) {
        if (contentType == null) return null;
        try {
            Charset charset = MediaType.parseMediaType(contentType).getCharset();
            return charset == null ? null : charset.name();
        } catch (IllegalArgumentException invalid) {
            return null; // Let jsoup detect a BOM or a charset declared in the document.
        }
    }

    private static Stream<String> values(List<Element> tags, String... names) {
        return Arrays.stream(names).flatMap(name -> tags.stream()
                .filter(tag -> name.equalsIgnoreCase(tag.attr("property").strip())
                        || name.equalsIgnoreCase(tag.attr("name").strip()))
                .map(tag -> tag.attr("content")));
    }

    private static String clean(String value, int limit) {
        String text = SPACE.matcher(CONTROLS.matcher(value).replaceAll("")).replaceAll(" ").strip();
        if (text.length() <= limit) return text;
        int end = Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end).stripTrailing();
    }

    private static URI imageUri(URI finalUri, String value) {
        if (value.isEmpty() || value.startsWith("#") || value.length() > IMAGE_URL_LIMIT
                || CONTROLS.matcher(value).find()) return null;
        try {
            // Ignore any <base> supplied by the page. The client checks the destination before fetching it.
            URI uri = finalUri.resolve(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) return null;
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.toString().length() > IMAGE_URL_LIMIT) return null;
            return uri;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
