package spring.study.memo.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.memo.config.MemoAutosaveProperties;
import spring.study.memo.dto.MemoDraft;
import spring.study.memo.repository.MemoDraftRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

@Service
@Slf4j
@RequiredArgsConstructor
public class MemoDraftService {
    private final MemoDraftRepository draftRepository;
    private final MemoAutosaveProperties properties;

    public Optional<MemoDraft> find(Long id) {
        return redis(() -> draftRepository.find(id));
    }

    public <T> T withLock(Long id, Function<String, T> work) {
        if (id == null || id < 1) throw new ResourceNotFoundException("메모를 찾을 수 없습니다");
        String token = UUID.randomUUID().toString();
        if (!redis(() -> draftRepository.lock(id, token, properties.getLockMs())))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "메모를 저장하고 있습니다. 잠시 후 다시 시도해 주세요");

        try {
            return work.apply(token);
        } finally {
            try {
                draftRepository.unlock(id, token);
            } catch (RuntimeException failure) {
                // The token has a TTL. Never hide a save error or replay a successful write on unlock failure.
                log.warn("Memo lock release failed. memoId={}", id);
            }
        }
    }

    public void removeForWithdrawal(Long id, long ownerId) {
        withLock(id, token -> {
            Optional<MemoDraft> current = find(id);
            if (current.isEmpty() || current.get().ownerId() == ownerId) remove(id, token);
            return null;
        });
    }

    public void requireDurability() {
        if (properties.isRequireDurableRedis())
            redis(() -> {
                draftRepository.requireDurability();

                return null;
            });
    }

    public void store(MemoDraft draft, String token) {
        redis(() -> {
            draftRepository.store(draft, token, dueAt(draft), properties.getCleanTtlSeconds());

            return null;
        });
    }

    public long dueAt(MemoDraft draft) {
        return Math.max(draft.retryAt(), Math.min(draft.changedAt() + properties.getIdleMs(), draft.dirtySince() + properties.getMaxDirtyMs()));
    }

    public void remove(Long id, String token) {
        redis(() -> {
            draftRepository.remove(id, token);

            return null;
        });
    }

    public List<Long> due() {
        return redis(() -> draftRepository.due(System.currentTimeMillis(), properties.getBatchSize()));
    }

    public MemoDraft retry(MemoDraft draft) {
        long delay = Math.min(properties.getRetryMaxMs(), 1000L << Math.min(draft.attempts(), 16));

        return new MemoDraft(draft.memo(), draft.ownerId(), draft.persistedVersion(), draft.dirtySince(), draft.changedAt(),
                System.currentTimeMillis() + delay, draft.attempts() + 1, draft.deleted(), draft.conflicted(), draft.operationKey());
    }

    private <T> T redis(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (DataAccessException | IllegalStateException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "일시적으로 메모를 불러오거나 저장하지 못했어요. 작성 중인 내용은 복사해 보관한 뒤 잠시 후 다시 시도해 주세요", exception);
        }
    }
}
