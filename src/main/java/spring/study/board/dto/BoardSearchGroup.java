package spring.study.board.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum BoardSearchGroup {
    CONTENT("게시글 본문"), AUTHOR("게시글 작성자"), COMMENT("댓글"), REPLY("답글");

    private final String label;
}
