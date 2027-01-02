package spring.study.chat.preview;

import java.net.IDN;
import java.net.URI;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Match chatWebLinks in message-view.js without letting a client supply a separate destination. */
final class MessageLink {
    private static final Pattern WEB = Pattern.compile(
            "(?iU)(?:^|[\\s\\uFEFF(\\[{<\"'“‘「『【])((?:https?://|www\\.)[^\\s\\uFEFF<>\"'“”‘’「」『』【】]+)");
    private static final Pattern UNSAFE = Pattern.compile("[\\\\\\p{Cc}\\u202a-\\u202e\\u2066-\\u2069]");
    private static final String PUNCTUATION = ".,;:!?…。！？，、";

    private MessageLink() {}

    static Optional<URI> first(String text) {
        if (text == null) return Optional.empty();
        var matches = WEB.matcher(text);
        // The card belongs to the first link. Never fetch a different destination as a fallback.
        if (!matches.find()) return Optional.empty();
        String value = matches.group(1);
        if (value.length() > 2048 || UNSAFE.matcher(value).find()) return Optional.empty();
        value = trimEnd(value);
        if (value.regionMatches(true, 0, "www.", 0, 4)) value = "https://" + value;
        int fragment = value.indexOf('#');
        if (fragment >= 0) value = value.substring(0, fragment);
        try {
            URI uri = URI.create(value);
            String authority = uri.getRawAuthority();
            if (authority == null || authority.contains("@")) return Optional.empty();
            if (uri.getHost() == null) {
                int port = authority.indexOf(':');
                String host = port < 0 ? authority : authority.substring(0, port);
                String normalized = Normalizer.normalize(host.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
                String ascii = IDN.toASCII(normalized, IDN.USE_STD3_ASCII_RULES);
                // Reject lossy IDNA mappings (e.g. ß to ss) before connecting to a different host.
                if (!IDN.toUnicode(ascii).equals(normalized)) return Optional.empty();
                String rest = value.substring(uri.getScheme().length() + 3 + host.length());
                uri = URI.create(uri.getScheme() + "://" + ascii + rest);
            }
            return uri.getHost() == null || uri.getPort() > 65535 ? Optional.empty() : Optional.of(uri);
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    private static String trimEnd(String value) {
        int[] balance = new int[3];
        for (int i = 0; i < value.length(); i++) {
            int open = "([{".indexOf(value.charAt(i));
            int close = ")]}".indexOf(value.charAt(i));
            if (open >= 0) balance[open]++;
            if (close >= 0) balance[close]--;
        }
        int end = value.length();
        while (end > 0) {
            char last = value.charAt(end - 1);
            int close = ")]}".indexOf(last);
            if (close >= 0 && balance[close] < 0) balance[close]++;
            else if (PUNCTUATION.indexOf(last) < 0) break;
            end--;
        }
        return value.substring(0, end);
    }
}
