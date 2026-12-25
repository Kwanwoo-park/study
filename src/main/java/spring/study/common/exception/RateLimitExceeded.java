package spring.study.common.exception;

import jakarta.servlet.http.HttpServletRequest;

public class RateLimitExceeded extends RuntimeException {
    private final long retryAfter;
    private final String reason;

    public RateLimitExceeded(long retryAfter) {
        this(retryAfter, "요청 횟수 제한");
    }

    public RateLimitExceeded(long retryAfter, String reason) {
        this(retryAfter, reason, "요청 한도를 초과했습니다. " + retryAfter + "초 후 다시 시도해 주세요.");
    }

    public RateLimitExceeded(long retryAfter, String reason, String message) {
        super(message);
        this.retryAfter = retryAfter;
        this.reason = reason;
    }

    public String retryAfter() {
        return Long.toString(retryAfter);
    }

    public void mark(HttpServletRequest request) {
        request.setAttribute(RateLimitExceeded.class.getName(), reason);
    }

    public static boolean isRejection(HttpServletRequest request, int status) {
        return reason(request, status) != null;
    }

    public static String reason(HttpServletRequest request, int status) {
        return status == 429 && request.getAttribute(RateLimitExceeded.class.getName()) instanceof String text ? text : null;
    }
}
