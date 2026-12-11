package spring.study.common.exception;

import jakarta.servlet.http.HttpServletRequest;

public class RateLimitExceeded extends RuntimeException {
    private final long retryAfter;

    public RateLimitExceeded(long retryAfter) {
        super("요청 한도를 초과했습니다. " + retryAfter + "초 후 다시 시도해 주세요.");
        this.retryAfter = retryAfter;
    }

    public String retryAfter() {
        return Long.toString(retryAfter);
    }

    public void mark(HttpServletRequest request) {
        request.setAttribute(RateLimitExceeded.class.getName(), Boolean.TRUE);
    }

    public static boolean isRejection(HttpServletRequest request, int status) {
        return status == 429 && Boolean.TRUE.equals(request.getAttribute(RateLimitExceeded.class.getName()));
    }
}
