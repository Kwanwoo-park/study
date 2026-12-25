package spring.study.admin.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import spring.study.admin.controller.AdminRecoveryController;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Role;

import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AdminSessionCheckTest {
    @Test
    void recentProofNeededForAllRecoveryChangesButNotTheOverview() throws Exception {
        var check = new AdminSessionCheck();
        var request = new MockHttpServletRequest();
        request.setAttribute(JwtAuthenticationFilter.class.getName() + ".verifiedRole", Role.ADMIN);
        var controller = mock(AdminRecoveryController.class);
        for (var method : AdminRecoveryController.class.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isPublic(method.getModifiers())) continue;
            var action = new HandlerMethod(controller, method);
            var response = new MockHttpServletResponse();
            request.setAttribute(JwtAuthenticationFilter.ADMIN_VERIFIED_AT, Instant.now().minusSeconds(601));
            boolean read = method.getName().equals("page");
            assertThat(check.preHandle(request, response, action)).isEqualTo(read);
            if (!read) {
                assertThat(response.getStatus()).isEqualTo(403);
                assertThat(response.getContentAsString()).contains("ADMIN_RELOGIN_REQUIRED");
            }
            request.setAttribute(JwtAuthenticationFilter.ADMIN_VERIFIED_AT, Instant.now());
            assertThat(check.preHandle(request, new MockHttpServletResponse(), action)).isTrue();
        }
    }
}
