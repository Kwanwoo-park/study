package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RooftopAccessTest {
    @Test
    void checksGuestDeviceIpAndAccountOnSocketJoin() {
        IpBlockService blocks = mock(IpBlockService.class);
        RefreshTokenService tokens = mock(RefreshTokenService.class);
        MemberService members = mock(MemberService.class);
        RooftopAccess access = new RooftopAccess(new IpBlockClientAddress(List.of()), blocks, tokens, members);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ws/playground");
        request.setRemoteAddr("192.0.2.1");
        ServletServerHttpRequest servlet = new ServletServerHttpRequest(request);
        ServletServerHttpResponse response = new ServletServerHttpResponse(new MockHttpServletResponse());
        Map<String, Object> attributes = new HashMap<>();
        assertThat(access.beforeHandshake(servlet, response, null, attributes)).isFalse();

        Member member = Member.builder().id(17L).name("하늘").role(Role.USER).build();
        request.setUserPrincipal(UsernamePasswordAuthenticationToken.authenticated(member, null, member.getAuthorities()));
        assertThat(access.beforeHandshake(servlet, response, null, attributes)).isFalse();
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID, "device");
        when(blocks.permits("192.0.2.1")).thenReturn(true);
        assertThat(access.beforeHandshake(servlet, response, null, attributes)).isFalse();
        when(tokens.isSessionValid("device", 17L)).thenReturn(true);
        when(members.findById(17L)).thenReturn(member);
        assertThat(access.beforeHandshake(servlet, response, null, attributes)).isTrue();
        assertThat(attributes.get(RooftopAccess.LOGIN)).isEqualTo(new RooftopAccess.Login(17, "device", "192.0.2.1"));
        when(blocks.permits("192.0.2.1")).thenReturn(false);
        assertThat(access.beforeHandshake(servlet, response, null, attributes)).isFalse();
        when(blocks.permits("192.0.2.1")).thenReturn(true);
        member.ban();
        assertThat(access.beforeHandshake(servlet, response, null, attributes)).isFalse();
    }
}
