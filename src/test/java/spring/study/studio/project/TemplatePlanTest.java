package spring.study.studio.project;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.*;

class TemplatePlanTest {
    private static final LocalDate START = LocalDate.of(2027, 12, 31);

    @Test void supportsFixedAndRelativeDatesWithoutTreatingInlineTextAsTasks() {
        TemplatePlan plan = TemplatePlan.read("# 새해\n문장 - [ ] 예시\n- [X] 계획 @+1\n- [ ] 결과 @2028-02-29\n- [ ] 날짜 없음", START);
        assertThat(plan.notes()).isEqualTo("# 새해\n문장 - [ ] 예시");
        assertThat(plan.steps()).containsExactly(
                new TemplatePlan.Step("계획", START.plusDays(1)),
                new TemplatePlan.Step("결과", LocalDate.of(2028, 2, 29)),
                new TemplatePlan.Step("날짜 없음", null));
    }

    @Test void rejectsInvalidDatesAndOversizedImportsBeforeWritingAnything() {
        assertThatThrownBy(() -> TemplatePlan.read("- [ ] 계획 @2027-02-29", START)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> TemplatePlan.read("- [ ] 계획\n".repeat(51), START)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> TemplatePlan.read("- [ ] " + "가".repeat(256), START)).isInstanceOf(ResponseStatusException.class);
    }
}
