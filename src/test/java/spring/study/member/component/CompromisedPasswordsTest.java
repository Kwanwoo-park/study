package spring.study.member.component;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import static org.assertj.core.api.Assertions.*;

class CompromisedPasswordsTest {
    @Test
    void matchesOnlyPositiveCountsAndSendsOnlyRangePrefix() {
        CompromisedPasswords service = new CompromisedPasswords("required") {
            @Override String range(String prefix) {
                assertThat(prefix).isEqualTo("A9993");
                return "E364706816ABA3E25717850C26C9CD0D89D:5\r\n";
            }
        };
        assertThatThrownBy(() -> service.check("abc")).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400");
        assertThatCode(() -> {
            assertThat(CompromisedPasswords.listed("F".repeat(35) + ":0", "F".repeat(35))).isFalse();
        }).doesNotThrowAnyException();
    }

    @Test
    void serviceOutageRespectsConfiguredPolicy() {
        for (String mode : new String[]{"off", "best-effort", "required"}) {
            CompromisedPasswords service = new CompromisedPasswords(mode) {
                @Override String range(String prefix) throws IOException {
                    assertThat(mode).isNotEqualTo("off");
                    throw new IOException();
                }
            };
            if (mode.equals("required")) {
                assertThatThrownBy(() -> service.check("abc")).hasMessageContaining("503");
            } else service.check("abc");
        }
    }
}
