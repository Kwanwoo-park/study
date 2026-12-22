package spring.study.common.dto;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;

public record Reactions(Map<String, Long> counts, String mine) {
    public static final String LIKE = "❤️";
    public static final Reactions EMPTY = new Reactions(Map.of(), null);
    private static final Set<String> CHOICES = Set.of(LIKE, "👍", "😂", "😮", "😢", "👏");

    public static void validate(String emoji) {
        if (emoji == null || (!emoji.isEmpty() && !CHOICES.contains(emoji))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "반응을 확인해 주세요.");
        }
    }

    public long total() {
        return counts.values().stream().mapToLong(Long::longValue).sum();
    }
}
