package spring.study.board.dto;

import org.springframework.data.domain.Slice;
import spring.study.board.entity.Board;
import spring.study.common.dto.PageView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.LongSupplier;

public record BoardFeedPage(List<BoardResponseDto> boards, int nextCursor, String nextBefore, Long totalCount) {
    public static BoardFeedPage from(Slice<Board> slice, BoardCursor cursor, LongSupplier count,
                                     Function<Board, BoardResponseDto> project) {
        int next = PageView.nextCursor(cursor.page(), slice.hasNext());
        String before = next == 0 ? null : BoardCursor.next(slice.getContent());
        Long total = cursor.id() == null ? count.getAsLong() : null;
        return new BoardFeedPage(slice.map(project).getContent(), next, before, total);
    }

    public static BoardFeedPage search(Slice<Board> slice, Function<Board, BoardResponseDto> project) {
        int next = PageView.nextCursor(slice.getNumber(), slice.hasNext());
        return new BoardFeedPage(slice.map(project).getContent(), next, null, null);
    }

    public List<Long> ids() {
        return boards.stream().map(BoardResponseDto::getId).toList();
    }

    public Map<String, Object> response() {
        Map<String, Object> data = new HashMap<>();
        data.put("result", 10L);
        data.put("boards", boards);
        data.put("nextCursor", nextCursor);
        if (totalCount != null) data.put("totalCount", totalCount);
        if (nextBefore != null) data.put("nextBefore", nextBefore);
        return data;
    }
}
