package spring.study.favorite.dto;

import lombok.Getter;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

@Getter
public final class FavoriteResponseDto {
    public record Profile(Long id, String email, String name, String profile, Role role, CommonVisibility visibility) {}
    public record BoardRef(Long id) {}

    private final Long id;
    private final Profile member;
    private final BoardRef board;
    private final String emoji;

    public FavoriteResponseDto(Long id, String emoji, Long boardId, Long memberId, String email,
                               String name, String profile, Role role, CommonVisibility visibility) {
        this.id = id;
        this.emoji = emoji;
        this.member = new Profile(memberId, email, name, Member.normalizeProfile(profile), role, visibility);
        this.board = new BoardRef(boardId);
    }
}
