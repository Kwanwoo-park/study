package spring.study.memo.dto;

import java.time.LocalDateTime;

public record MemoSnapshot(String title, String content, LocalDateTime savedAt) {}
