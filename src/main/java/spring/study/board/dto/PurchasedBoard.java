package spring.study.board.dto;

import java.time.LocalDateTime;

public record PurchasedBoard(Long boardId, String author, String preview, long amount, LocalDateTime purchasedAt) {}
