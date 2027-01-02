package spring.study.common.dto;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import spring.study.common.component.PageQueries;

import static org.assertj.core.api.Assertions.assertThat;

class PageViewTest {
    @Test
    void largeOffsetsKeepTheDifferentSearchAndCatalogPolicies() {
        int last = Integer.MAX_VALUE / 10;
        assertThat(PageQueries.validOffset(last, 10)).isTrue();
        assertThat(PageQueries.validOffset(last + 1, 10)).isFalse();
        assertThat(PageQueries.validOffset(0, 0)).isFalse();
        assertThat(PageQueries.newestFirst(last + 1, 10, "createdAt").getPageNumber()).isZero();
        assertThat(PageQueries.clamped(last + 1, 10).getPageNumber()).isEqualTo(last);
        Sort sort = Sort.by("dueDate", "id");
        var bounded = PageQueries.bounded(-1, 101, 100, sort);
        assertThat(bounded.getPageNumber()).isZero();
        assertThat(bounded.getPageSize()).isEqualTo(100);
        assertThat(bounded.getSort()).isEqualTo(sort);
    }

    @Test
    void cursorIsOneBasedAndStopsAtTheLastItemWithoutWrapping() {
        assertThat(PageView.nextCursor(0, 10, 0)).isZero();
        assertThat(PageView.nextCursor(1, 10, 20)).isZero();
        assertThat(PageView.nextCursor(1, 10, 21)).isEqualTo(3);
        assertThat(PageView.nextCursor(100_000_000, 30, 3_000_000_000L)).isZero();
        assertThat(PageView.nextCursor(Integer.MAX_VALUE - 1, 1, Long.MAX_VALUE)).isZero();
    }
}
