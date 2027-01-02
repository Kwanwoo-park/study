package spring.study.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.component.BusinessResponse;

/** Shared input, authorization and lookup checks for HTTP endpoints. */
public final class RequestChecks {
    private RequestChecks() {}

    public static void require(boolean valid, String reason) {
        if (!valid) throw BusinessResponse.INVALID_INPUT.expected(
                new ResponseStatusException(HttpStatus.BAD_REQUEST, reason));
    }

    public static void allowed(boolean valid) {
        if (!valid) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이 작업을 할 권한이 없습니다.");
    }

    public static <T> T found(T value) {
        if (value == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "해당 항목을 찾을 수 없습니다.");
        return value;
    }

    public static String text(String value, int max) {
        String trimmed = value == null ? "" : value.strip();
        require(!trimmed.isEmpty() && trimmed.length() <= max, "1~" + max + "자 사이로 입력해 주세요.");
        return trimmed;
    }
}
