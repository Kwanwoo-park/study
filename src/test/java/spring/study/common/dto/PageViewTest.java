package spring.study.common.dto;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageViewTest {
    @Test
    void retainsPageMetadataForTemplates() {
        var request = PageRequest.of(1, 2);
        var view = PageView.of(new PageImpl<>(List.of("last"), request, 3));
        assertThat(view.list()).containsExactly("last");
        assertThat(view.paging()).isEqualTo(request);
        assertThat(view.totalCnt()).isEqualTo(3);
        assertThat(view.totalPage()).isEqualTo(2);
    }

    @Test
    void cursorIsOneBasedAndStopsAtTheLastItemWithoutWrapping() {
        assertThat(PageView.nextCursor(0, 10, 0)).isZero();
        assertThat(PageView.nextCursor(0, 10, 11)).isEqualTo(2);
        assertThat(PageView.nextCursor(1, 10, 20)).isZero();
        assertThat(PageView.nextCursor(1, 10, 21)).isEqualTo(3);
        assertThat(PageView.nextCursor(100_000_000, 30, 3_000_000_000L)).isZero();
        assertThat(PageView.nextCursor(Integer.MAX_VALUE - 1, 1, Long.MAX_VALUE)).isZero();
    }
}
