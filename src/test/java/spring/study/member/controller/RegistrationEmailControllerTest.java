package spring.study.member.controller;

import spring.study.common.component.RequestRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.facade.RegistrationEmailViewFacade;
import spring.study.member.service.MemberService;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RegistrationEmailControllerTest {
    @Test
    void registrationPageRequiresSameSessionProof() throws Exception {
        EmailVerificationService verification = mock(EmailVerificationService.class);
        RegistrationEmailController controller = new RegistrationEmailController(
                new RegistrationEmailViewFacade(verification, mock(MemberService.class), mock(RequestRateLimiter.class)));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setViewResolvers(new InternalResourceViewResolver("/templates/", ".html"))
                .build();
        String email = "member@example.test";
        String attempt = "attempt";
        when(verification.sendRegistrationCode(email)).thenReturn(attempt);

        mvc.perform(get("/member/register"))
                .andExpect(redirectedUrl("/member/register/verify"));
        MockHttpSession session = (MockHttpSession) mvc.perform(post("/member/register/verify/send").param("email", email))
                .andExpect(redirectedUrl("/member/register/verify"))
                .andReturn().getRequest().getSession(false);

        when(verification.pendingSignupEmail(attempt)).thenReturn(email);
        when(verification.registrationResendSeconds(email)).thenReturn(17L);
        mvc.perform(get("/member/register/verify").session(session))
                .andExpect(model().attribute("resendAfterSeconds", 17L));

        mvc.perform(post("/member/register/verify").session(session).param("code", "a123A567"))
                .andExpect(redirectedUrl("/member/register"));
        verify(verification).verifyRegistrationCode(attempt, "a123A567");
        when(verification.verifiedSignupEmail(attempt)).thenReturn(email);
        mvc.perform(get("/member/register").session(session))
                .andExpect(view().name("member/register"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(model().attribute("email", email));
        mvc.perform(get("/member/register").session(new MockHttpSession()))
                .andExpect(redirectedUrl("/member/register/verify"));
        mvc.perform(get("/member/register/verify").session(session))
                .andExpect(redirectedUrl("/member/register"));

        mvc.perform(post("/member/register/verify/restart").session(session))
                .andExpect(redirectedUrl("/member/register/verify"));
        verify(verification).clearRegistration(attempt);
        mvc.perform(get("/member/register").session(session))
                .andExpect(redirectedUrl("/member/register/verify"));
    }
}
