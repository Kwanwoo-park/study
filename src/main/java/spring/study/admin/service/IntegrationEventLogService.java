package spring.study.admin.service;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.dto.IntegrationEventLogItem;
import spring.study.admin.dto.IntegrationEventLogResponse;
import spring.study.admin.entity.IntegrationEventLog;
import spring.study.admin.entity.IntegrationEventLogBroker;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import spring.study.admin.dto.IntegrationEventLogDiagnostics;
import spring.study.admin.dto.IntegrationEventLogEntry;
import spring.study.admin.repository.IntegrationEventLogRepository;
import spring.study.common.dto.EntityIdProjection;
import spring.study.common.dto.PageView;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationEventLogService {
    private static final int MAX_CAPACITY = 30;
    private static final int WRITE_BATCH_SIZE = 100;
    private static final int DELETE_BATCH_SIZE = 1_000;
    private static final int MAX_DELETE_BATCHES = 10;
    private static final long WARNING_INTERVAL_MS = 60_000;

    @Value("${admin.event-log.enabled:true}")
    private boolean enabled;
    @Value("${admin.event-log.capacity:30}")
    private int capacity;
    @Value("${admin.event-log.retention-days:7}")
    private int retentionDays;

    private final IntegrationEventLogRepository integrationEventLogRepository;

    private ArrayBlockingQueue<IntegrationEventLogEntry> queue;
    private String instanceId;
    private AtomicLong dropped;
    private AtomicLong storageFailures;
    private AtomicLong nextWarningAt;
    private List<IntegrationEventLogEntry> pending;

    private volatile int pendingCount;
    private volatile LocalDateTime lastSavedAt;

    @PostConstruct
    void init() {
        queue = new ArrayBlockingQueue<>(Math.max(1, Math.min(capacity, MAX_CAPACITY)));
        instanceId = UUID.randomUUID().toString();
        dropped = new AtomicLong();
        storageFailures = new AtomicLong();
        nextWarningAt = new AtomicLong();
        pending = List.of();
    }

    public void record(IntegrationEventLogRoute route, IntegrationEventLogOperation operation,
                       IntegrationEventLogOutcome outcome, Long referenceId, int count, Throwable error) {
        record(route, operation, outcome, referenceId, count, null, null, error);
    }

    public void record(IntegrationEventLogRoute route, IntegrationEventLogOperation operation,
                       IntegrationEventLogOutcome outcome, Long referenceId, int count,
                       Integer attempt, Long subscribers, Throwable error) {
        if (!enabled) return;

        offer(entry(route, operation, outcome, referenceId, count, attempt, subscribers, error));
    }

    public void afterCommit(IntegrationEventLogRoute route, IntegrationEventLogOperation operation,
                            IntegrationEventLogOutcome outcome, Long referenceId, int count,
                            Integer attempt, Throwable error) {
        if (!enabled) return;

        IntegrationEventLogEntry entry = entry(route, operation, outcome, referenceId, count, attempt, null, error);

        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            offer(entry);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                offer(entry);
            }
        });
    }

    private void collectBatch() {
        // Retry an unsaved batch before taking any more entries off the queue.
        if (!pending.isEmpty()) return;
        List<IntegrationEventLogEntry> batch = new ArrayList<>(WRITE_BATCH_SIZE);
        queue.drainTo(batch, WRITE_BATCH_SIZE);
        pending = batch;
        pendingCount = batch.size();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public synchronized void flush() {
        if (!enabled) return;

        collectBatch();
        if (pending.isEmpty()) return;

        try {
            integrationEventLogRepository.saveAllAndFlush(pending.stream().map(IntegrationEventLog::new).toList());

            pending = List.of();
            pendingCount = 0;
            lastSavedAt = LocalDateTime.now();
        } catch (RuntimeException exception) {
            storageFailures.incrementAndGet();
            warn("storage-unavailable");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void cleanup() {
        if (!enabled) return;

        try {
            LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);

            PageRequest oldest = PageRequest.of(0, DELETE_BATCH_SIZE);
            for (int batch = 0; batch < MAX_DELETE_BATCHES; batch++) {
                List<Long> ids = integrationEventLogRepository
                        .findByOccurredAtBeforeOrderByOccurredAtAscIdAsc(cutoff, oldest)
                        .stream().map(EntityIdProjection::id).toList();

                if (ids.isEmpty()) break;
                integrationEventLogRepository.deleteAllByIdInBatch(ids);
                if (ids.size() < DELETE_BATCH_SIZE) break;
            }
        } catch (RuntimeException exception) {
            storageFailures.incrementAndGet();
            warn("cleanup-unavailable");
        }
    }

    @Transactional(readOnly = true)
    public IntegrationEventLogItem findById(long id) {
        LocalDateTime since = LocalDateTime.now().minusDays(retentionDays);

        return integrationEventLogRepository.findById(id)
                .filter(log -> !log.getOccurredAt().isBefore(since))
                .map(IntegrationEventLogItem::new)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "기록이 없거나 보관 기간이 지나 삭제되었습니다."));
    }

    @Transactional(readOnly = true)
    public IntegrationEventLogResponse find(IntegrationEventLogBroker broker, IntegrationEventLogOperation operation,
                                             IntegrationEventLogOutcome outcome, Long beforeId, int hours) {
        if ((beforeId != null && beforeId < 1) || hours < 1 || hours > 720) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 기간과 페이지를 확인해 주세요");
        }

        LocalDateTime since = LocalDateTime.now().minusHours(Math.min(hours, retentionDays * 24L));
        Slice<IntegrationEventLogItem> page = integrationEventLogRepository.search(since,
                broker, operation, outcome, beforeId, PageRequest.of(0, 50))
                .map(IntegrationEventLogItem::new);
        return new IntegrationEventLogResponse(page.getContent(), PageView.nextBeforeId(page, IntegrationEventLogItem::id),
                retentionDays, diagnostics());
    }

    private IntegrationEventLogDiagnostics diagnostics() {
        return new IntegrationEventLogDiagnostics(enabled, instanceId, queue.size() + pendingCount, dropped.get(), storageFailures.get(), lastSavedAt);
    }

    private IntegrationEventLogEntry entry(IntegrationEventLogRoute route, IntegrationEventLogOperation operation,
                                           IntegrationEventLogOutcome outcome, Long referenceId, int count,
                                           Integer attempt, Long subscribers, Throwable error) {
        String errorType = error == null ? null : NestedExceptionUtils.getMostSpecificCause(error).getClass().getName();

        if (errorType != null && errorType.length() > 255)
            errorType = errorType.substring(0, 255);

        return new IntegrationEventLogEntry(LocalDateTime.now(), instanceId, route, operation, outcome,
                referenceId, Math.max(0, count), attempt, subscribers, errorType);
    }

    private void offer(IntegrationEventLogEntry entry) {
        if (!queue.offer(entry)) {
            dropped.incrementAndGet();
            warn("buffer-full");
        }
    }

    private void warn(String reason) {
        long now = System.currentTimeMillis(), previous = nextWarningAt.get();

        if (now >= previous && nextWarningAt.compareAndSet(previous, now + WARNING_INTERVAL_MS)) {
            log.warn("Integration event log degraded: reason={}, dropped={}, storageFailures={}", reason, dropped.get(), storageFailures.get());
        }
    }
}
