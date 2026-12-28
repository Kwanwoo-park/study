package spring.study.recommendation.dto;

import spring.study.recommendation.entity.RecommendedVideo;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record VideoLink(String url, String frame, String provider, String defaultTitle, String thumbnail) {
    private static final Pattern YOUTUBE_PATH = Pattern.compile("/(?:shorts|live|embed)/([\\w-]{11})/?");
    private static final Pattern FILE_PATH = Pattern.compile("/[^/]+[.](mp4|webm|m4v)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern VIMEO_PATH = Pattern.compile("/(?:video/)?([1-9][0-9]{0,11})(?:/([A-Za-z0-9]{6,64}))?/?");

    public static Optional<String> imageUrl(String input) {
        return httpsUrl(input).map(URI::toString);
    }

    private static Optional<URI> httpsUrl(String input) {
        if (input == null || input.isBlank() || input.length() > RecommendedVideo.URL_LIMIT) return Optional.empty();
        URI uri;
        try {
            uri = new URI(input.strip());
        } catch (URISyntaxException invalid) {
            return Optional.empty();
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)) {
            return Optional.empty();
        }

        return Optional.of(uri);
    }

    public static Optional<VideoLink> parse(String input) {
        return httpsUrl(input).flatMap(VideoLink::parseVideo);
    }

    // Only known providers produce an iframe. A file URL is used solely as a video source.
    private static Optional<VideoLink> parseVideo(URI uri) {
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getRawPath();
        return switch (host) {
            case "youtu.be", "www.youtu.be" -> youtube(path.replaceFirst("^/", "").replaceFirst("/$", ""));
            case "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com",
                 "youtube-nocookie.com", "www.youtube-nocookie.com" -> {
                if (path.equals("/watch")) yield youtube(parameter(uri, "v"));
                Matcher match = YOUTUBE_PATH.matcher(path);
                yield match.matches() ? youtube(match.group(1)) : Optional.empty();
            }
            case "vimeo.com", "www.vimeo.com", "player.vimeo.com" -> vimeo(uri);
            default -> {
                if (!FILE_PATH.matcher(path).find()) yield Optional.empty();
                String file = uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1);
                yield Optional.of(new VideoLink(uri.toString(), null, "동영상 파일", file, null));
            }
        };
    }

    private static Optional<VideoLink> youtube(String id) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) return Optional.empty();
        return Optional.of(new VideoLink("https://www.youtube.com/watch?v=" + id,
                "https://www.youtube-nocookie.com/embed/" + id + "?playsinline=1&rel=0", "YouTube",
                "YouTube 영상 · " + id, "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg"));
    }

    private static Optional<VideoLink> vimeo(URI uri) {
        Matcher match = VIMEO_PATH.matcher(uri.getRawPath());
        if (!match.matches()) return Optional.empty();
        String id = match.group(1);
        String hash = match.group(2) != null ? match.group(2) : parameter(uri, "h");
        if (hash != null && !hash.matches("[A-Za-z0-9]{6,64}")) return Optional.empty();
        String source = "https://vimeo.com/" + id + (hash == null ? "" : "/" + hash);
        String params = hash == null ? "?dnt=1" : "?h=" + hash + "&dnt=1";
        return Optional.of(new VideoLink(source, "https://player.vimeo.com/video/" + id + params,
                "Vimeo", "Vimeo 영상 · " + id, null));
    }

    private static String parameter(URI uri, String name) {
        if (uri.getRawQuery() == null) return null;
        for (String entry : uri.getRawQuery().split("&")) {
            if (entry.startsWith(name + "=")) return entry.substring(name.length() + 1);
        }
        return null;
    }

    public String playerUrl(boolean autoplay) {
        if (frame == null) return null;
        if ("YouTube".equals(provider)) {
            return frame + "&enablejsapi=1" + (autoplay ? "&autoplay=1&mute=1" : "");
        }
        return autoplay ? frame + "&autoplay=1&muted=1" : frame;
    }

    // Replacing a video must also invalidate its browser metadata, without storing signed URLs.
    public String durationKey() {
        return UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)).toString();
    }

    public String youtubeId() {
        return "YouTube".equals(provider) ? url.substring(url.lastIndexOf('=') + 1) : null;
    }
}
