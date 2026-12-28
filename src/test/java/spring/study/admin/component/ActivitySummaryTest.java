package spring.study.admin.component;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    @ParameterizedTest
    @ValueSource(strings = {"/board/main", "/api/board/load"})
    void boardPageAndRequestsUseTheSameBoardMetric(String pattern) {
        complete(1L, pattern);
        assertThat(stats.snapshot()).singleElement().satisfies(day ->
                assertThat(day.usage()).isEqualTo(Map.of("board", 100L)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/studio/maintenance", "/api/studio/token"})
    void pollingAndTokenRequestsDoNotCreateVisits(String pattern) {
        complete(1L, pattern);
        complete(1L, pattern);
        assertThat(stats.snapshot()).isEmpty();
    }

    @Test
    void pollingFromTheBoardPageDoesNotInflateStudioUsage() {
        complete(2L, "/board/main");
        complete(2L, "/api/board/load");
        complete(2L, "/api/studio/maintenance");
        complete(3L, "/studio");
        complete(3L, "/api/studio/month/{month}");
        assertThat(stats.snapshot()).singleElement().satisfies(day -> {
            assertThat(day.members()).isEqualTo(2);
            assertThat(day.usage()).isEqualTo(Map.of("board", 50L, "studio", 50L));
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
        assertThat(stats.snapshot()).hasSize(2);
        ActivitySummary.Day row = stats.snapshot().get(0);
        assertThat(row.members()).isEqualTo(3);
        assertThat(row.returning()).isOne();
        assertThat(row.returnPercent()).isEqualTo(50);
        assertThat(row.usage()).containsEntry("board", 33L).containsEntry("todo", 67L);
    }
}
