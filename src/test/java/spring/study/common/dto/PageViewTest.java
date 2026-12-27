package spring.study.common.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PageViewTest {
    @Test
    void cursorIsOneBasedAndStopsAtTheLastItemWithoutWrapping() {
        assertThat(PageView.nextCursor(0, 10, 0)).isZero();
        assertThat(PageView.nextCursor(1, 10, 20)).isZero();
        assertThat(PageView.nextCursor(1, 10, 21)).isEqualTo(3);
        assertThat(PageView.nextCursor(100_000_000, 30, 3_000_000_000L)).isZero();
        assertThat(PageView.nextCursor(Integer.MAX_VALUE - 1, 1, Long.MAX_VALUE)).isZero();
    }
}
