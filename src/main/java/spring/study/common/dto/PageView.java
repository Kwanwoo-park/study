package spring.study.common.dto;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;

import java.util.List;
import java.util.function.Function;

/** Keeps the existing Thymeleaf field names and cursor formats used by the feeds. */
public record PageView<T>(List<T> list, Pageable paging, long totalCnt, int totalPage) {
    public static <T> PageView<T> of(Page<T> page) {
        return new PageView<>(page.getContent(), page.getPageable(), page.getTotalElements(), page.getTotalPages());
    }

    public static int nextCursor(int page, int size, long total) {
        long consumed = (page + 1L) * size;
        return nextCursor(page, consumed < total);
    }

    public static int nextCursor(int page, boolean hasNext) {
        return hasNext && page < Integer.MAX_VALUE - 1 ? page + 2 : 0;
    }

    /** For descending ID queries the next request starts strictly before the last returned row. */
    public static <T> Long nextBeforeId(Slice<T> page, Function<T, Long> id) {
        if (!page.hasNext()) return null;
        return id.apply(page.getContent().get(page.getNumberOfElements() - 1));
    }
}
