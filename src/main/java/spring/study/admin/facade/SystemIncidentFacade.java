package spring.study.admin.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import spring.study.admin.component.ClientErrorIpBlocker;
import spring.study.admin.dto.IncidentRequestContext;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.component.BusinessResponse;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.jwt.component.JwtAuthenticationFilter;

import java.time.Instant;
import java.util.Set;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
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
    private final ClientErrorIpBlocker clientErrorIpBlocks;

    public void record(HttpServletRequest request, int status, Throwable error) {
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
        String address = clientAddress.resolve(request);
        String path = request.getRequestURI();
        String decision = null;
        if (status >= 400 && status < 500) {
            try {
                decision = decide(request, status, path, address);
            } catch (RuntimeException failure) {
                decision = "차단 판정 저장 실패";
                log.error("4xx 자동 IP 차단 기록 저장 실패", failure);
            }
        }
        return new IncidentRequestContext(request.getMethod(), path, address, decision);
    }

    private String decide(HttpServletRequest request, int status, String path, String address) {
        if (status == 404) {
            String route = path.substring(request.getContextPath().length());
            if (RETIRED_PATHS.contains(route) || RETIRED_REVIEW.matcher(route).matches()) return "두 기준 모두 제외 · 종료된 기능";
            if (isExpectedNotFound(route)) return "두 기준 모두 제외 · 정적 파일 또는 삭제된 게시글";
        }
        if (RateLimitExceeded.isRejection(request, status)) return "두 기준 모두 제외 · 요청 횟수 제한";
        if (JwtAuthenticationFilter.isAdminRequest(request)) return "두 기준 모두 제외 · 관리자 요청";
        if (!clientAddress.canAutoBlock(address)) return "두 기준 모두 제외 · 자동 차단 대상이 아닌 주소";
        return clientErrorIpBlocks.evaluate(address, Instant.now(), path.substring(0, Math.min(path.length(), 500)),
                status, BusinessResponse.reason(request, status));
    }

    private boolean isExpectedNotFound(String path) {
        return EXPECTED_MISSING.contains(path) || path.startsWith("/css/") || path.startsWith("/js/")
                || path.startsWith("/img/");
    }
}
