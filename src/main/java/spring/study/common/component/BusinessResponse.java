package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Only server code can mark an expected outcome. Keep logging the actual HTTP response. */
public enum BusinessResponse {
    INVALID_INPUT(400, "업무 입력값 검증"),
    PAYMENT_APPROVAL(428, "거래 승인 대기"),
    UPLOAD_LIMIT(413, "업로드 용량 초과"),
    VIDEO_RANGE(416, "재생할 수 없는 동영상 구간"),
    CHAT_PENDING(404, "채팅 메시지 저장 대기"),
    VIDEO_MISSING(404, "추천 영상 삭제됨"),
    DUPLICATE_EMAIL(409, "이미 등록된 이메일"),
    DUPLICATE_PHONE(409, "이미 등록된 전화번호"),
    CONFLICT(409, "업무 상태 충돌");

    private static final String KEY = BusinessResponse.class.getName();
    private final int status;
    private final String reason;

    BusinessResponse(int status, String reason) {
        this.status = status;
        this.reason = reason;
    }

    public <T> T expected(T response) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            attrs.getRequest().setAttribute(KEY, this);
        }
        return response;
    }

    public static String reason(HttpServletRequest request, int status) {
        if (!(request.getAttribute(KEY) instanceof BusinessResponse mark) || mark.status != status) return null;
        if (mark == CONFLICT && request.getRequestURI().startsWith(request.getContextPath() + "/api/memos/")) {
            return "메모 동시 편집 충돌";
        }
        return mark.reason;
    }
}
