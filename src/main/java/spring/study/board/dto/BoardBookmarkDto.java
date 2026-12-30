package spring.study.board.dto;

import spring.study.board.entity.BoardImg;

public record BoardBookmarkDto(Long boardId, String author, String content, String thumbnailUrl) {
    public BoardBookmarkDto(Long boardId, String author, String content, Long imageId, String source) {
        this(boardId, author, content, BoardImg.previewUrl(boardId, imageId, source));
    }
}
