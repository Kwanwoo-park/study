package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.catalina.connector.ClientAbortException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.common.exception.RateLimitExceeded;
import spring.study.common.exception.SessionRequiredException;
import spring.study.common.web.ApiResponses;

import java.io.IOException;
import java.util.Map;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(SessionRequiredException.class)
    public ResponseEntity<?> sessionRequired(SessionRequiredException error) {
        return ApiResponses.status(HttpStatus.UNAUTHORIZED, Map.of("message", error.getMessage()));
    }

    @ExceptionHandler(RateLimitExceeded.class)
    public ResponseEntity<?> rateLimited(RateLimitExceeded exceeded, HttpServletRequest request) {
        exceeded.mark(request);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.RETRY_AFTER, exceeded.retryAfter())
                .body(Map.of("result", -429, "message", exceeded.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleBadRequest(IllegalArgumentException e) {
        return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of(
                "result", -10,
                "message", e.getMessage()
        )));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<?> missingRequestPart(MissingServletRequestPartException e) {
        return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of(
                "result", -400,
                "message", "업로드할 파일을 다시 선택하여 주십시오"
        )));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> uploadTooLarge(MaxUploadSizeExceededException e) {
        return BusinessResponse.UPLOAD_LIMIT.expected(ApiResponses.status(HttpStatus.CONTENT_TOO_LARGE, Map.of(
                "result", -413,
                "message", "업로드 가능한 파일 용량을 초과하였습니다"
        )));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<?> handleIllegalState(IllegalStateException e) {
        return handleEtc(e);
    }

    @ExceptionHandler(BusinessStateException.class)
    public ResponseEntity<?> handleBusinessState(BusinessStateException e) {
        return BusinessResponse.CONFLICT.expected(ApiResponses.status(HttpStatus.CONFLICT, Map.of(
                "result", -409, "message", e.getMessage())));
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<?> handleNotFound(ResourceNotFoundException e) {
        return ApiResponses.status(HttpStatus.NOT_FOUND, Map.of(
                "result", -404,
                "message", e.getMessage()
        ));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Void> missingStaticResource() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(ClientAbortException.class)
    public void handleClientAbort(ClientAbortException e) {
        log.debug("클라이언트가 연결을 종료했습니다: {}", e.getMessage());
    }

    @ExceptionHandler(IOException.class)
    public void handleIOException(IOException e) {
        log.debug("연결이 종료되었습니다: {}", e.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<?> handleAccessDenied(AccessDeniedException e) {
        return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of("result", -403));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> handleResponseStatus(ResponseStatusException e) {
        return ApiResponses.status(e.getStatusCode(), Map.of(
                "result", -e.getStatusCode().value(),
                "message", e.getReason() == null ? "요청을 처리할 수 없습니다" : e.getReason()
        ));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleEtc(Exception e) {
        if (e instanceof ErrorResponse error) {
            HttpStatusCode status = error.getStatusCode();
            if (status.is5xxServerError()) log.error("서버 오류", e);
            return ResponseEntity.status(status).headers(error.getHeaders()).build();
        }
        log.error("서버 오류", e);
        return ApiResponses.status(HttpStatus.INTERNAL_SERVER_ERROR, Map.of("result", -500));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<?> invalidFilter() {
        return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of("result", -400, "message", "조회 조건을 확인해 주세요")));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<?> databaseError(DataAccessException error) {
        log.error("서버 오류", error);
        return ApiResponses.status(HttpStatus.SERVICE_UNAVAILABLE, Map.of("result", -503, "message", "데이터를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<?> invalidRequest() {
        return ApiResponses.badRequest(Map.of("message", "메모 내용, 색상과 버전 정보를 확인해 주세요"));
    }
}
