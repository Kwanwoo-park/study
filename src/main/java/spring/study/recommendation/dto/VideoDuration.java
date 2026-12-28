package spring.study.recommendation.dto;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VideoDuration {
    public static final int MAX_SECONDS = 1000 * 3600 - 1;
    private static final Pattern CLOCK = Pattern.compile("(?:(\\d{1,3}):)?(\\d{1,2}):([0-5]\\d)");

    private VideoDuration() {}

    public static Integer parse(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher clock = CLOCK.matcher(text.strip());
        if (!clock.matches()) throw new IllegalArgumentException();
        int hours = clock.group(1) == null ? 0 : Integer.parseInt(clock.group(1));
        int minutes = Integer.parseInt(clock.group(2));
        if (clock.group(1) != null && minutes >= 60) throw new IllegalArgumentException();
        int seconds = hours * 3600 + minutes * 60 + Integer.parseInt(clock.group(3));
        if (seconds == 0) throw new IllegalArgumentException();
        return seconds;
    }

    public static String format(Integer seconds) {
        if (seconds == null || seconds <= 0) return "";
        if (seconds < 3600) return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        return String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }
}
