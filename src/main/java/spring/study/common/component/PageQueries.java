package spring.study.common.component;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.function.Function;

public final class PageQueries {
    private PageQueries() {}

    public static PageRequest newestFirst(int page, int size, String timestamp) {
        int index = page < 0 || page > Integer.MAX_VALUE / size ? 0 : page;
        return PageRequest.of(index, size, Sort.by(Sort.Direction.DESC, timestamp, "id"));
    }

    /** Retry once with the same filters and sorting if the requested page has disappeared. */
    public static <T> Page<T> withLastPageFallback(PageRequest request, Function<Pageable, Page<T>> query) {
        Page<T> result = query.apply(request);
        if (request.getPageNumber() == 0 || !result.isEmpty()) return result;
        return query.apply(request.withPage(Math.max(0, result.getTotalPages() - 1)));
    }
}
