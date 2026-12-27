package spring.study.admin.service;

import spring.study.admin.dto.IncidentRequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.repository.SystemIncidentRepository;
import spring.study.common.dto.EntityIdProjection;
import spring.study.common.exception.ResourceNotFoundException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SystemIncidentService {
    private static final int HISTORY_PAGE_SIZE = 30;

    private final SystemIncidentRepository systemIncidentRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(IncidentRequestContext request, int status, Throwable error) {
        Throwable cause = error == null ? null : NestedExceptionUtils.getMostSpecificCause(error);
        LocalDateTime occurredAt = LocalDateTime.now();
        String requestMethod = limit(valueOrDefault(request.method(), "UNKNOWN"), 10);
        String requestPath = limit(valueOrDefault(request.path(), "UNKNOWN"), 500);
        String requestIp = valueOrDefault(request.ipAddress(), "UNKNOWN");
        String exceptionType = cause == null ? "HTTP" : limit(cause.getClass().getName(), 255);
        HttpStatus httpStatus = HttpStatus.resolve(status);
        String reason = httpStatus == null ? "HTTP " + status : httpStatus.getReasonPhrase();
        // Client errors can include submitted values in their exception messages.
        String errorMessage = status >= 500 && cause != null
                ? limit(sanitize(valueOrDefault(cause.getMessage(), reason)), 1000) : reason;
        String key = openKey(Integer.toString(status), requestMethod, requestPath, requestIp, exceptionType, errorMessage);
        if (request.blockDecision() != null) key = openKey(key, request.blockDecision());
        Long existingId = systemIncidentRepository.findByOpenKey(key)
                .map(EntityIdProjection::id).orElse(null);

        if (existingId != null && systemIncidentRepository.recordRecurrence(existingId, occurredAt) > 0) return;

        systemIncidentRepository.save(SystemIncident.builder()
                .occurredAt(occurredAt)
                .requestMethod(requestMethod)
                .requestPath(requestPath)
                .requestIp(requestIp)
                .httpStatus(status)
                .exceptionType(exceptionType)
                .errorMessage(errorMessage)
                .openKey(key)
                .blockDecision(request.blockDecision())
                .build());
    }

    @Transactional(readOnly = true)
    public List<SystemIncident> recentPending() {
        return systemIncidentRepository.findTop30ByAcknowledgedFalseOrderByOccurredAtDesc();
    }

    @Transactional(readOnly = true)
    public Page<SystemIncident> findOne(long id) {
        return new org.springframework.data.domain.PageImpl<>(systemIncidentRepository.findById(id).stream().toList());
    }

    public static HttpStatus.Series statusSeries(String status) {
        if ("4xx".equals(status)) return HttpStatus.Series.CLIENT_ERROR;
        if ("5xx".equals(status)) return HttpStatus.Series.SERVER_ERROR;
        return null;
    }

    @Transactional(readOnly = true)
    public Page<SystemIncident> findHistory(int page, HttpStatus.Series series) {
        int pageNumber = page < 0 || page > Integer.MAX_VALUE / HISTORY_PAGE_SIZE ? 0 : page;
        PageRequest pageable = PageRequest.of(pageNumber, HISTORY_PAGE_SIZE, Sort.by(Sort.Direction.DESC, "occurredAt", "id"));
        Page<SystemIncident> incidents = findHistoryPage(pageable, series);
        if (pageNumber > 0 && incidents.isEmpty()) {
            return findHistoryPage(pageable.withPage(Math.max(0, incidents.getTotalPages() - 1)), series);
        }
        return incidents;
    }

    private Page<SystemIncident> findHistoryPage(Pageable pageable, HttpStatus.Series series) {
        if (series == null) return systemIncidentRepository.findAll(pageable);
        int firstStatus = series.value() * 100;
        return systemIncidentRepository.findByHttpStatusBetween(firstStatus, firstStatus + 99, pageable);
    }

    @Transactional(readOnly = true)
    public long countUnacknowledged() {
        return systemIncidentRepository.countByAcknowledgedFalse();
    }

    @Transactional(readOnly = true)
    public String findRequestIp(long id) {
        return systemIncidentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("존재하지 않는 장애 기록입니다"))
                .getRequestIp();
    }

    @Transactional
    public void acknowledge(Long id) {
        SystemIncident incident = systemIncidentRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("존재하지 않는 장애 기록입니다"));

        if (!incident.isAcknowledged()) {
            incident.acknowledge(LocalDateTime.now());
        }
    }

    @Transactional
    public int acknowledgeAll() {
        return systemIncidentRepository.acknowledgeAll(LocalDateTime.now());
    }

    private String openKey(String... fields) {
        StringBuilder value = new StringBuilder();
        for (String field : fields) {
            value.append(field.length()).append(':').append(field);
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다", error);
        }
    }

    private String sanitize(String value) {
        return value.replaceAll("[\\r\\n\\t]+", " ").trim();
    }

    private String valueOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private String limit(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
