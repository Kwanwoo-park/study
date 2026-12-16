package spring.study.board.dto;

import org.springframework.data.domain.PageRequest;
import spring.study.board.entity.Board;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/** Keep the one-based legacy response cursor even when the database uses a keyset. */
public record BoardCursor(int page, int limit, LocalDateTime time, Long id) {
    public static BoardCursor parse(int page, int limit, String before) {
        page = Math.max(0, page);
        limit = Math.max(1, Math.min(50, limit));
        if (before == null || before.isBlank()) return new BoardCursor(page, limit, null, null);
        try {
            int split = before.lastIndexOf('|');
            if (split > 0 && before.length() <= 64) {
                long id = Long.parseLong(before.substring(split + 1));
                if (id > 0) return new BoardCursor(page, limit, LocalDateTime.parse(before.substring(0, split)), id);
            }
        } catch (DateTimeParseException | NumberFormatException ignored) {
            // Do not echo untrusted cursor contents.
        }
        throw new IllegalArgumentException("게시글 조회 위치가 올바르지 않습니다.");
    }

    public PageRequest pageable() {
        return PageRequest.of(id == null ? page : 0, limit);
    }

    public static String next(List<Board> page) {
        Board last = page.get(page.size() - 1);
        return last.getRegisterTime() + "|" + last.getId();
    }
}
