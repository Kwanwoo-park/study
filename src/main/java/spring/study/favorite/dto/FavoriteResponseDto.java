package spring.study.favorite.dto;

import lombok.Getter;
import spring.study.common.entity.CommonVisibility;
import spring.study.favorite.entity.Favorite;
import spring.study.member.entity.Role;

@Getter
public final class FavoriteResponseDto {
    public record Profile(Long id, String email, String name, String profile, Role role, CommonVisibility visibility) {}
    public record BoardRef(Long id) {}

    private final Long id;
    private final Profile member;
    private final BoardRef board;
    private final String emoji;

    public FavoriteResponseDto(Favorite entity) {
        this.id = entity.getId();
        this.emoji = entity.getEmoji();
        var user = entity.getMember();
        this.member = new Profile(user.getId(), user.getEmail(), user.getName(), user.getProfile(),
                user.getRole(), user.getVisibility());
        this.board = new BoardRef(entity.getBoard().getId());
    }
}
