package spring.study.memo.dto;

import spring.study.memo.entity.MemoColor;

import java.time.LocalDateTime;
import java.util.UUID;

public record MemoDraft(MemoResponseDto memo, long ownerId, long persistedVersion,
                        long dirtySince, long changedAt, long retryAt, int attempts,
                        boolean deleted, boolean conflicted, String operationKey) {
    public static MemoDraft persisted(MemoResponseDto memo, long ownerId) {
        return new MemoDraft(memo, ownerId, memo.version(), 0, 0, 0, 0, false, false, null);
    }

    public MemoDraft edit(MemoText text, MemoColor color, boolean pinned, String key) {
        if (key != null) {
            UUID.fromString(key);
            if (key.equals(operationKey)) return this;
        }
        text.validateLength();
        if (color == null) throw new IllegalArgumentException("메모 색상을 선택해 주세요");

        if (memo.title().equals(text.title()) && memo.content().equals(text.content())
                && memo.color() == color && memo.pinned() == pinned) {
            return new MemoDraft(memo, ownerId, persistedVersion, dirtySince, changedAt, retryAt, attempts,
                    false, false, key);
        }

        long now = System.currentTimeMillis();
        MemoResponseDto edited = new MemoResponseDto(memo.id(), text.title(), text.content(), color, pinned,
                memo.version() + 1, memo.createdAt(), LocalDateTime.now());
        // Keep the first unsaved edit's deadline even while the user continues typing.
        return new MemoDraft(edited, ownerId, persistedVersion, pending() ? dirtySince : now, now, retryAt, attempts,
                false, false, key);
    }

    public MemoDraft markDeleted(long now) {
        return new MemoDraft(memo, ownerId, persistedVersion, now, now, 0, 0, true, false, operationKey);
    }

    public MemoDraft markConflicted() {
        return new MemoDraft(memo, ownerId, persistedVersion, dirtySince, changedAt, 0, attempts,
                false, true, operationKey);
    }

    public MemoDraft retryAt(long nextAttempt) {
        return new MemoDraft(memo, ownerId, persistedVersion, dirtySince, changedAt, nextAttempt, attempts + 1,
                deleted, conflicted, operationKey);
    }

    public MemoDraft acknowledged() {
        return new MemoDraft(memo, ownerId, memo.version(), 0, 0, 0, 0, false, false, operationKey);
    }

    public boolean pending() {
        return deleted || memo.version() != persistedVersion;
    }

    public MemoResponseDto response() {
        return new MemoResponseDto(memo.id(), memo.title(), memo.content(), memo.color(), memo.pinned(),
                memo.version(), memo.createdAt(), memo.updatedAt(), pending(), conflicted);
    }
}
