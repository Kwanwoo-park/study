package spring.study.board.dto;

public record BoardPurchaseRequest(Long boardId, String account, long expectedPrice) {}
