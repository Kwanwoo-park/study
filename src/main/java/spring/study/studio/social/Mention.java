package spring.study.studio.social;

import spring.study.board.entity.Board;
import spring.study.member.entity.Member;

public record Mention(Board post, Member sender, String text, Long comment, Long reply) {
    public static Mention post(Board board) {
        return new Mention(board, board.getMember(), board.getContent(), null, null);
    }
}
