package spring.study.common.component;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IpBlockClientAddressTest {
    @Test
    void directRequestsKeepTheConnectionAddress() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("::ffff:198.51.100.20");
        request.addHeader("X-Forwarded-For", "203.0.113.12");

        assertThat(new IpBlockClientAddress(List.of()).resolve(request)).isEqualTo("198.51.100.20");
    }

    @Test
    void enforcesBlocksUsingTrustedProxyChain() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.22");
        request.addHeader("X-Forwarded-For", "203.0.113.12, 192.0.2.21");

        assertThat(new IpBlockClientAddress(List.of("192.0.2.0/24")).resolve(request)).isEqualTo("203.0.113.12");
    }

    @Test
    void walkStartsAtLastHeaderAndStopsAtFirstUntrustedHop() {
        IpBlockClientAddress source = new IpBlockClientAddress(List.of("192.0.2.0/24"), true, "X-Forwarded-For");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.22");
        request.addHeader("X-Forwarded-For", "203.0.113.10");
        request.addHeader("X-Forwarded-For", "198.51.100.60, 192.0.2.18");
        assertThat(source.resolve(request)).isEqualTo("198.51.100.60");
        request.removeHeader("X-Forwarded-For");
        request.addHeader("X-Forwarded-For", "203.0.113.10, invalid, 192.0.2.18");
        request.addHeader("X-Real-IP", "203.0.113.10");
        assertThat(source.origin(request).route()).isEqualTo(IpBlockClientAddress.Route.INVALID_PROXY);
    }

    @Test
    void singleAddressHeaderHasToComeFromConfiguredProxyAndBeUnambiguous() {
        IpBlockClientAddress source = new IpBlockClientAddress(List.of("192.0.2.22"), true, "CF-Connecting-IP");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.8");
        request.addHeader("CF-Connecting-IP", "203.0.113.11");
        request.addHeader("X-Forwarded-For", "203.0.113.10");
        assertThat(ClientIpResolver.resolve(request)).isEqualTo("10.0.0.8");
        assertThat(source.origin(request).route()).isEqualTo(IpBlockClientAddress.Route.DIRECT_DENIED);
        request.setRemoteAddr("192.0.2.22");
        assertThat(source.resolve(request)).isEqualTo("203.0.113.11");
        request.addHeader("CF-Connecting-IP", "203.0.113.12");
        assertThat(source.origin(request).route()).isEqualTo(IpBlockClientAddress.Route.INVALID_PROXY);
        assertThatThrownBy(() -> new IpBlockClientAddress(List.of("0.0.0.0/0"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IpBlockClientAddress(List.of(), true, "X-Forwarded-For"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
