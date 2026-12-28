package spring.study.memo.component;

import org.junit.jupiter.api.Test;
import spring.study.memo.config.MemoAutosaveProperties;
import spring.study.memo.dto.MemoDraft;
import spring.study.memo.entity.MemoDraftCleanup;
import spring.study.memo.repository.MemoDraftRepository;
import spring.study.memo.repository.MemoDraftCleanupRepository;
import spring.study.memo.service.MemoDraftService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static org.mockito.Mockito.*;

class MemoDraftCleanupWorkerTest {
    @Test
    void retriesBusyDraftAndNeverRemovesAnotherOwnersDraft() {
        MemoDraftCleanupRepository jobs = mock(MemoDraftCleanupRepository.class);
        MemoDraftRepository redis = mock(MemoDraftRepository.class);
        MemoDraftService drafts = new MemoDraftService(redis, new MemoAutosaveProperties());
        MemoDraftCleanup first = new MemoDraftCleanup(10L, 1L);
        MemoDraftCleanup next = new MemoDraftCleanup(11L, 1L);
        MemoDraftCleanup mismatched = new MemoDraftCleanup(12L, 1L);
        MemoDraft otherDraft = mock(MemoDraft.class);
        when(otherDraft.ownerId()).thenReturn(2L);
        when(jobs.findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(any())).thenReturn(List.of(first, next, mismatched));
        when(redis.lock(anyLong(), anyString(), anyLong())).thenReturn(true);
        when(redis.lock(eq(10L), anyString(), anyLong())).thenReturn(false);
        when(redis.find(11L)).thenReturn(Optional.empty());
        when(redis.find(12L)).thenReturn(Optional.of(otherDraft));

        new MemoDraftCleanupWorker(jobs, drafts).cleanup();

        verify(jobs).defer(eq(10L), any(Instant.class));
        verify(jobs, never()).deleteById(10L);
        verify(redis).remove(eq(11L), anyString());
        verify(redis).unlock(eq(11L), anyString());
        verify(jobs).deleteById(11L);
        verify(redis, never()).remove(eq(12L), anyString());
        verify(redis).unlock(eq(12L), anyString());
    }
}
