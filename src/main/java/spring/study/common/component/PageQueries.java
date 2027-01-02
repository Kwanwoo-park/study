package spring.study.common.component;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.function.Function;

public final class PageQueries {
    private PageQueries() {}

    public static boolean validOffset(int page, int size) {
        return page >= 0 && size > 0 && page <= Integer.MAX_VALUE / size;
    }

    /** Fixed-size catalogs clamp large page numbers instead of restarting at the first page. */
    public static PageRequest clamped(int page, int size) {
        return PageRequest.of(Math.max(0, Math.min(page, Integer.MAX_VALUE / size)), size);
    }

    public static int boundedSize(int size, int maximum) {
        return Math.min(Math.max(size, 1), maximum);
    }

    public static PageRequest bounded(int page, int size, int maximum, Sort sort) {
        return PageRequest.of(Math.max(page, 0), boundedSize(size, maximum), sort);
    }

    public static PageRequest newestFirst(int page, int size, String timestamp) {
        int index = validOffset(page, size) ? page : 0;
        return PageRequest.of(index, size, Sort.by(Sort.Direction.DESC, timestamp, "id"));
    }

    /** Retry once with the same filters and sorting if the requested page has disappeared. */
    public static <T> Page<T> withLastPageFallback(PageRequest request, Function<Pageable, Page<T>> query) {
        Page<T> result = query.apply(request);
        if (request.getPageNumber() == 0 || !result.isEmpty()) return result;
        return query.apply(request.withPage(Math.max(0, result.getTotalPages() - 1)));
    }
}
