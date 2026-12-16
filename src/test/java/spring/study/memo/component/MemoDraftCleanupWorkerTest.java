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
        var jobs = mock(MemoDraftCleanupRepository.class);
        var redis = mock(MemoDraftRepository.class);
        var drafts = new MemoDraftService(redis, new MemoAutosaveProperties());
        var first = new MemoDraftCleanup(10L, 1L);
        var next = new MemoDraftCleanup(11L, 1L);
        var mismatched = new MemoDraftCleanup(12L, 1L);
        var otherDraft = mock(MemoDraft.class);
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
