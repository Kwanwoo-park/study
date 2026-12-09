package spring.study.chat.dto;

import java.time.LocalDateTime;

public record ChatSearchResult(String id, String text, LocalDateTime sentAt) {}
