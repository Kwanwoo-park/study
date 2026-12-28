package spring.study.admin.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import spring.study.admin.dto.IncidentRequestContext;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.component.BusinessResponse;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.component.IpBlockFilter;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Role;

import java.util.Set;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class SystemIncidentFacade {
    private static final Set<String> EXPECTED_MISSING = Set.of("/favicon.ico", "/service-worker.js",
            "/manifest.json", "/board/view", "/api/board/detail", "/api/board/view/delete");
    // Old clients and bookmarks can still request these retired pages.
    private static final Set<String> RETIRED_PATHS = Set.of("/portfolio", "/portfolio/", "/portfolio/index.html",
            "/portfolio/app.js", "/portfolio/styles.css", "/portfolio/print.css", "/api/portfolio/pdf",
            "/book-reviews", "/book-reviews/write", "/api/book-reviews");
    private static final Pattern RETIRED_REVIEW = Pattern.compile("/(?:book-reviews/[0-9]+(?:/edit)?|api/book-reviews/[0-9]+)");
    private final SystemIncidentService incidents;
    private final IpBlockClientAddress clientAddress;

    public void record(HttpServletRequest request, int status, Throwable error) {
        if (status == 428 && request != null && BusinessResponse.reason(request, status) != null) return;
        IncidentRequestContext context = context(request, status);
        try {
            incidents.record(context, status, error);
        } catch (DataIntegrityViolationException | PessimisticLockingFailureException concurrentWrite) {
            // Another transaction can create the open record before this transaction inserts it.
            incidents.record(context, status, error);
        }
    }

    private IncidentRequestContext context(HttpServletRequest request, int status) {
        if (request == null) return new IncidentRequestContext(null, null, null);
        IpBlockClientAddress.Origin origin = clientAddress.origin(request);
        String path = request.getRequestURI();
        String decision = null;
        if (status >= 400 && status < 500) {
            Role role = JwtAuthenticationFilter.verifiedRole(request);
            String session = role == null ? "인증 미확인" : role == Role.ADMIN ? "관리자 세션" : "회원 세션";
            String outcome = switch (origin.route()) {
                case DIRECT_DENIED, INVALID_PROXY, UNKNOWN -> "인증 전 요청 거부";
                default -> reason(request, status, path);
            };
            decision = origin.route().description + " · " + session + " · " + outcome;
        }
        return new IncidentRequestContext(request.getMethod(), path, origin.address(), decision);
    }

    // A response status is diagnostic evidence only. Authentication and request limits are enforced at entry.
    private String reason(HttpServletRequest request, int status, String path) {
        if (Boolean.TRUE.equals(request.getAttribute(IpBlockFilter.BLOCKED))) return "기존 IP 차단 적용";
        String rateLimit = RateLimitExceeded.reason(request, status);
        if (rateLimit != null) return "일시 제한 (" + rateLimit + ")";
        String business = BusinessResponse.reason(request, status);
        if (business != null) return "제외 (" + business + ")";
        String route = path.substring(request.getContextPath().length());
        if (status == 404) {
            if (RETIRED_PATHS.contains(route) || RETIRED_REVIEW.matcher(route).matches()) return "종료된 기능";
            if (isExpectedNotFound(route)) return "정적 파일 또는 삭제된 게시글";
        }
        return switch (route) {
            case "/api/member/login", "/api/mobile/auth/login" -> "로그인 응답 · 중복 집계 없음";
            case "/api/mobile/auth/refresh" -> "인증 갱신 응답";
            default -> "오류 기록만 유지";
        };
    }

    private boolean isExpectedNotFound(String path) {
        return EXPECTED_MISSING.contains(path) || path.startsWith("/css/") || path.startsWith("/js/")
                || path.startsWith("/img/");
    }
}
