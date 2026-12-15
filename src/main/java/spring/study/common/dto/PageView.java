package spring.study.common.dto;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

/** Keeps the existing Thymeleaf field names and the one-based cursor used by the feeds. */
public record PageView<T>(List<T> list, Pageable paging, long totalCnt, int totalPage) {
    public static <T> PageView<T> of(Page<T> page) {
        return new PageView<>(page.getContent(), page.getPageable(), page.getTotalElements(), page.getTotalPages());
    }

    public static int nextCursor(int page, int size, long total) {
        long consumed = (page + 1L) * size;
        if (consumed >= total || page >= Integer.MAX_VALUE - 1) return 0;
        return page + 2;
    }
}
