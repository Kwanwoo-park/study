package spring.study.admin.component;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerMapping;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ActivitySummaryTest {
    private final ActivitySummary stats = new ActivitySummary();

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private void complete(long memberId, String pattern) {
        Member member = Member.builder().id(memberId).build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(member, null, List.of()));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
        stats.afterCompletion(request, new MockHttpServletResponse(), this, null);
    }

    @Test
    void pageAndApiVisitsShareUsageMetricsWithoutCountingBackgroundRequests() {
        complete(1L, "/api/studio/maintenance");
        complete(1L, "/api/studio/token");
        assertThat(stats.snapshot()).isEmpty();

        complete(1L, "/board/main");
        complete(2L, "/api/board/load");
        complete(3L, "/studio");
        complete(3L, "/api/studio/month/{month}");
        assertThat(stats.snapshot()).singleElement().satisfies(day -> {
            assertThat(day.members()).isEqualTo(3);
            assertThat(day.usage()).isEqualTo(Map.of("board", 67L, "studio", 33L));
        });
    }

    @Test
    void repeatedRequestsCountOnlyOnceAndReturnUsesYesterdayAsDenominator() {
        LocalDate today = LocalDate.of(2026, 12, 17);
        stats.visit(today.minusDays(14), 8, "board");
        stats.visit(today.minusDays(1), 1, "board");
        stats.visit(today.minusDays(1), 2, "todo");
        stats.visit(today, 1, "board");
        stats.visit(today, 1, "board");
        stats.visit(today, 3, "todo");
        stats.visit(today, 4, "todo");
        List<ActivitySummary.Day> days = stats.snapshot();
        assertThat(days).hasSize(2);
        ActivitySummary.Day row = days.get(0);
        assertThat(row.members()).isEqualTo(3);
        assertThat(row.returning()).isOne();
        assertThat(row.returnPercent()).isEqualTo(50);
        assertThat(row.usage()).containsEntry("board", 33L).containsEntry("todo", 67L);
    }
}
