package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@Component
public class IpBlockClientAddress {
    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final Set<String> CLIENT_HEADERS = Set.of(FORWARDED_FOR, "X-Real-IP", "CF-Connecting-IP");
    private final IpAddressRanges trustedProxies;
    private final boolean proxyOnly;
    private final String header;

    public enum Route {
        DIRECT("직접 연결"), IGNORED_HEADER("직접 연결 · 전달 헤더 무시"),
        PROXY("신뢰 프록시 경유"), DIRECT_DENIED("프록시 외 직접 연결 거부"),
        INVALID_PROXY("프록시 전달 주소 확인 실패"), UNKNOWN("연결 주소 확인 실패");

        public final String description;
        Route(String description) { this.description = description; }
    }

    public record Origin(String address, Route route) {}
    public record Connection(String peer, String client, String route, String policy, boolean ignoredHeaders) {}

    public Connection connection(HttpServletRequest request) {
        Origin resolved = origin(request);
        return new Connection(ClientIpResolver.canonicalAddress(request.getRemoteAddr()), resolved.address(),
                resolved.route().description, policyDescription(), resolved.route() == Route.IGNORED_HEADER);
    }

    public IpBlockClientAddress(List<String> proxies) {
        this(proxies, false, FORWARDED_FOR);
    }

    @Autowired
    public IpBlockClientAddress(
            @Value("${security.ip-block.trusted-proxies:${STUDY_TRUSTED_PROXIES:}}") List<String> proxies,
            @Value("${security.ip-block.proxy-only:${STUDY_PROXY_ONLY:false}}") boolean proxyOnly,
            @Value("${security.ip-block.client-header:${STUDY_CLIENT_IP_HEADER:X-Forwarded-For}}") String header) {
        this.trustedProxies = new IpAddressRanges("security.ip-block.trusted-proxies", proxies);
        this.proxyOnly = proxyOnly;
        this.header = CLIENT_HEADERS.stream().filter(header::equalsIgnoreCase).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported security.ip-block.client-header"));
        if (proxyOnly && trustedProxies.isEmpty()) {
            throw new IllegalArgumentException("proxy-only requires security.ip-block.trusted-proxies");
        }
    }

    public String resolve(HttpServletRequest request) {
        return origin(request).address();
    }

    public Origin origin(HttpServletRequest request) {
        if (request.getAttribute(ClientIpResolver.RESOLVED_ADDRESS) instanceof Origin origin) return origin;
        String peer = ClientIpResolver.canonicalAddress(request.getRemoteAddr());
        if (peer == null) return new Origin(null, Route.UNKNOWN);
        if (!isTrustedProxy(peer)) {
            if (proxyOnly) return new Origin(peer, Route.DIRECT_DENIED);
            return new Origin(peer, hasForwardedAddressHeader(request) ? Route.IGNORED_HEADER : Route.DIRECT);
        }

        // Only the configured header is authoritative. Never skip an invalid hop or fall back to another header.
        ArrayList<String> headers = Collections.list(request.getHeaders(header));
        if (!FORWARDED_FOR.equals(header)) {
            String client = headers.size() == 1 ? ClientIpResolver.canonicalAddress(headers.get(0)) : null;
            if (client != null && !isTrustedProxy(client)) return new Origin(client, Route.PROXY);
        } else {
            String[] hops = String.join(",", headers).split(",", -1);
            for (int i = hops.length - 1; i >= 0; i--) {
                String hop = ClientIpResolver.canonicalAddress(hops[i]);
                if (hop == null) break;
                if (!isTrustedProxy(hop)) return new Origin(hop, Route.PROXY);
            }
        }
        return new Origin(peer, Route.INVALID_PROXY);
    }

    public String policyDescription() {
        if (trustedProxies.isEmpty()) return "신뢰 프록시 미설정 · 전달 헤더 사용 안 함";
        return (proxyOnly ? "프록시 전용" : "직접 연결도 허용") + " · " + header;
    }

    public boolean isTrustedProxy(String address) {
        return trustedProxies.contains(address);
    }

    static boolean hasForwardedAddressHeader(HttpServletRequest request) {
        return CLIENT_HEADERS.stream().anyMatch(name -> request.getHeader(name) != null)
                || request.getHeader("Forwarded") != null;
    }
}
