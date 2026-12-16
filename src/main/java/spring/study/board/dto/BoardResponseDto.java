package spring.study.board.dto;

import lombok.Getter;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;

import java.time.LocalDateTime;
import java.util.List;

@Getter
public final class BoardResponseDto {
    public record Author(Long id, String email, String name, String profile) {}
    public record Photo(Long id, String imgSrc) {}

    private final Long id;
    private final String content;
    private final Author member;
    private final CommonVisibility visibility;
    private final List<Photo> img;
    private final LocalDateTime registerTime;

    public BoardResponseDto(Board entity) {
        this.id = entity.getId();
        this.content = entity.getContent();
        var author = entity.getMember();
        this.member = new Author(author.getId(), author.getEmail(), author.getName(), author.getProfile());
        this.visibility = entity.getVisibility();
        this.img = entity.getImg().stream().map(image -> new Photo(image.getId(), image.getImgSrc())).toList();
        this.registerTime = entity.getRegisterTime();
    }
}
