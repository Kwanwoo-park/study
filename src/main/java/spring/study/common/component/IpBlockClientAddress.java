package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Set;

@Component
public class IpBlockClientAddress {
    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final Set<String> CLIENT_HEADERS = Set.of(FORWARDED_FOR, "X-Real-IP", "CF-Connecting-IP");
    private final List<IpAddressMatcher> trustedProxies;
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

    public IpBlockClientAddress(List<String> proxies) {
        this(proxies, false, FORWARDED_FOR);
    }

    @Autowired
    public IpBlockClientAddress(
            @Value("${security.ip-block.trusted-proxies:${STUDY_TRUSTED_PROXIES:}}") List<String> proxies,
            @Value("${security.ip-block.proxy-only:${STUDY_PROXY_ONLY:false}}") boolean proxyOnly,
            @Value("${security.ip-block.client-header:${STUDY_CLIENT_IP_HEADER:X-Forwarded-For}}") String header) {
        this.trustedProxies = proxies.stream().map(String::strip).filter(p -> !p.isEmpty()).map(this::matcher).toList();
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
            boolean forwarded = CLIENT_HEADERS.stream().anyMatch(name -> request.getHeader(name) != null)
                    || request.getHeader("Forwarded") != null;
            return new Origin(peer, forwarded ? Route.IGNORED_HEADER : Route.DIRECT);
        }

        // Only the configured header is authoritative. Never skip an invalid hop or fall back to another header.
        var headers = Collections.list(request.getHeaders(header));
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

    public boolean canAutoBlock(String address) {
        return address != null && !isTrustedProxy(address) && !ClientIpResolver.isLocalNetworkAddress(address);
    }

    public String policyDescription() {
        if (trustedProxies.isEmpty()) return "신뢰 프록시 미설정 · 전달 헤더 사용 안 함";
        return (proxyOnly ? "프록시 전용" : "직접 연결도 허용") + " · " + header;
    }

    public boolean isTrustedProxy(String address) {
        return trustedProxies.stream().anyMatch(proxy -> proxy.matches(address));
    }

    private IpAddressMatcher matcher(String proxy) {
        String[] parts = proxy.split("/", 2);
        String address = ClientIpResolver.canonicalAddress(parts[0]);
        if (address == null || (parts.length == 2 && (!parts[1].matches("[0-9]{1,3}")
                || Integer.parseInt(parts[1]) < 1 || Integer.parseInt(parts[1]) > (address.contains(":") ? 128 : 32)))) {
            throw new IllegalArgumentException("security.ip-block.trusted-proxies must contain specific IPs or CIDRs");
        }
        return new IpAddressMatcher(parts.length == 1 ? address : address + "/" + parts[1]);
    }
}
