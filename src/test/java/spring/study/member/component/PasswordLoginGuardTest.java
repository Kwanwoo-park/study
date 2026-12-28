package spring.study.member.component;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.service.IpBlockService;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PasswordLoginGuardTest {
    private static final String IP = "203.0.113.50";
    private static final String EMAIL = "member@example.test";
    private final MemberService members = mock(MemberService.class);
    private final IpBlockService blocks = mock(IpBlockService.class);
    private final PasswordAttemptLimiter limits = mock(PasswordAttemptLimiter.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final PasswordLoginGuard guard = new PasswordLoginGuard(members, encoder, blocks, limits);

    @Test
    void onlyWrongCredentialsCountAndCorrectCredentialsResetTheAccount() {
        PasswordAttemptLimiter.Attempt attempt = new PasswordAttemptLimiter.Attempt("request", List.of(), "account", "source");
        when(limits.reserve(IP, EMAIL)).thenReturn(attempt);
        when(limits.failed(attempt)).thenReturn(4, 3);
        Member member = Member.builder().email(EMAIL).role(Role.USER).pwd(encoder.encode("fixture")).build();
        when(members.findMemberOrNull(EMAIL)).thenReturn(null, member);
        for (int n = 0; n < 2; n++) {
            assertThatThrownBy(() -> guard.authenticate(EMAIL, "invalid", IP))
                    .isInstanceOf(BadCredentialsException.class).hasMessage("이메일이나 비밀번호를 확인해 주세요. 남은 시도 횟수는 " + (4 - n) + "회입니다.");
        }
        verify(limits, times(2)).failed(attempt);
        verify(limits, never()).release(any());
        assertThat(guard.authenticate(EMAIL, "fixture", "::ffff:" + IP)).isSameAs(member);
        verify(limits).succeeded(attempt);
        member.ban();
        assertThatThrownBy(() -> guard.authenticate(EMAIL, "fixture", IP)).isInstanceOf(DisabledException.class);
        verify(limits).release(attempt);
        verify(blocks, never()).block(any(), any());
    }

    @Test
    void manualBlocksAndCooldownsApplyBeforeLookup() {
        when(blocks.isBlocked(IP)).thenReturn(true, false);
        assertThatThrownBy(() -> guard.authenticate(EMAIL, "fixture", IP)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(limits);
        when(limits.reserve(IP, EMAIL)).thenThrow(new RateLimitExceeded(60));
        assertThatThrownBy(() -> guard.authenticate(EMAIL, "fixture", IP)).isInstanceOf(RateLimitExceeded.class);
        verifyNoInteractions(members);
    }
}
