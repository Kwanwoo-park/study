package spring.study.favorite.dto;

public record BoardFavoriteCount(Long boardId, String emoji, long total, long viewerMatches) {}
