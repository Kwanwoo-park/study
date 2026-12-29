package spring.study.common.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ApiResponses {
    private static final long SUCCESS = 10L;
    private static final long FAILURE = -10L;

    private ApiResponses() {}

    public static ResponseEntity<Map<String, Object>> ok() {
        return ok(Map.of());
    }

    public static ResponseEntity<Map<String, Object>> ok(Map<String, ?> fields) {
        return status(HttpStatus.OK, fields);
    }

    /** Keep each endpoint's optional paging fields and result code without exposing Page internals. */
    public static ResponseEntity<Map<String, Object>> page(Page<?> page, Map<String, ?> fields) {
        Map<String, Object> body = new LinkedHashMap<>(fields);
        body.put("list", page.getContent());
        body.put("page", page.getNumber());
        body.put("totalPages", page.getTotalPages());
        body.put("totalElements", page.getTotalElements());
        return ok(body);
    }

    public static ResponseEntity<Map<String, Object>> csrf(CsrfToken token) {
        return csrf(token, Map.of());
    }

    public static ResponseEntity<Map<String, Object>> csrf(CsrfToken token, Map<String, ?> fields) {
        Map<String, Object> body = new LinkedHashMap<>(fields);
        body.put("headerName", token.getHeaderName());
        body.put("token", token.getToken());
        return ok(body);
    }

    public static ResponseEntity<Map<String, Object>> badRequest(Map<String, ?> fields) {
        return status(HttpStatus.BAD_REQUEST, fields);
    }

    public static ResponseEntity<Map<String, Object>> status(HttpStatusCode status, Map<String, ?> fields) {
        Map<String, Object> body = new LinkedHashMap<>();
        // 기존 API에서 result로 내려 주는 ID, 건수, 업무별 코드는 그대로 유지한다.
        body.put("result", status.isError() ? FAILURE : SUCCESS);
        body.putAll(fields);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }

    public static <T> ResponseEntity<Payload<T>> object(T dto) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(payload(dto));
    }

    public static <T> Payload<T> payload(T dto) {
        return new Payload<>(SUCCESS, dto);
    }

    // DTO 자체를 변경하지 않고 HTTP 응답에서만 기존 필드와 같은 위치에 result를 추가한다.
    public record Payload<T>(long result, @JsonUnwrapped T fields) {}
}
