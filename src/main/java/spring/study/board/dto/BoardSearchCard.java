package spring.study.board.dto;

import org.springframework.data.domain.Slice;

public record BoardSearchCard(BoardSearchGroup group, Slice<BoardSearchHit> hits) {}
