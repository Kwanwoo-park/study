package spring.study.mail.component;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import spring.study.jwt.dto.SecurityNotice;
import spring.study.jwt.service.JwtCookieService;

import java.time.Duration;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SecurityNoticeListenerTest {
    @Test
    @SuppressWarnings("unchecked")
    void sameBrowserAlertsOnceAndPasswordChangesAlwaysAlert() {
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var markers = new HashSet<String>();
        when(values.setIfAbsent(anyString(), eq("1"), eq(Duration.ofDays(180))))
                .thenAnswer(call -> markers.add(call.getArgument(0)));
        var sender = mock(JavaMailSender.class);
        var listener = new SecurityNoticeListener(sender, redis, new JwtCookieService());
        ReflectionTestUtils.setField(listener, "from", "sender@example.test");
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        var event = new SecurityNotice(11L, "member@example.test", "WEB");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        try {
            listener.onNotice(event);
            var cookie = response.getCookie("study_browser");
            assertThat(cookie.isHttpOnly()).isTrue();
            request.setCookies(cookie);
            listener.onNotice(event);
            listener.onNotice(new SecurityNotice(11L, event.email(), null));
            assertThat(markers).hasSize(1).allMatch(k -> !k.contains(cookie.getValue()) && !k.contains(event.email()));
            verify(sender, timeout(2000).times(2)).send(any(SimpleMailMessage.class));
        } finally {
            listener.shutdown();
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
