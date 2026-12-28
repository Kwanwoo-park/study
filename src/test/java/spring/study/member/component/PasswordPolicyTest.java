package spring.study.member.component;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordPolicyTest {
    @Test
    void enforcesCharactersAndBcryptBytesAndRejectsPredictableValues() {
        String email = "someone@example.test";
        for (String value : new String[]{"not long", email, "password123456789", "가나다".repeat(6), "한".repeat(25)}) {
            assertThat(PasswordPolicy.problem(value, email)).isNotNull();
        }
        assertThat(PasswordPolicy.problem("봄길 산책을 마치고 차를 마신다", email)).isNull();
        assertThat(PasswordPolicy.problem("가".repeat(23) + "나", email)).isNull();
        assertThat(PasswordPolicy.problem("가".repeat(23) + "나a", email)).isNotNull();
    }
}
