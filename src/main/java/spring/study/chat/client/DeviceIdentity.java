package spring.study.chat.client;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import spring.study.jwt.component.JwtAuthenticationFilter;

public final class DeviceIdentity {
    private DeviceIdentity() {}
    private static HttpServletRequest current() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    // Client metadata is display-only. Session ownership always comes from the verified JWT.
    public static String platform() {
        HttpServletRequest request = current();
        String value = request == null ? null : request.getHeader("X-Chat-Platform");
        return value != null && value.matches("MACOS|IOS|ANDROID|WINDOWS|WEB") ? value : "MOBILE";
    }

    public static String session() {
        HttpServletRequest request = current();
        if (request == null) return null;
        Object value = request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        return value instanceof String id && !id.isBlank() ? id : null;
    }
}
