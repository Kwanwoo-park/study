package spring.study.board.dto;

import lombok.Getter;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.List;

@Getter
public final class BoardResponseDto {
    public record Author(Long id, String email, String name, String profile, boolean acceptsSupport) {}
    public record Photo(Long id, String imgSrc) {}

    private final Long id;
    private final String content;
    private final long price;
    private final String preview;
    private final boolean locked;
    private final int photoCount;
    private final Author member;
    private final CommonVisibility visibility;
    private final List<Photo> img;
    private final LocalDateTime registerTime;

    public BoardResponseDto(Board entity) {
        this(entity, entity.isPaid());
    }

    public BoardResponseDto(Board entity, boolean locked) {
        this.id = entity.getId();
        this.price = entity.getPrice();
        this.preview = entity.getPreview();
        this.locked = locked;
        this.photoCount = entity.getImg().size();
        this.content = locked ? "" : entity.getContent();
        Member author = entity.getMember();
        this.member = new Author(author.getId(), author.getEmail(), author.getName(), author.getProfile(), author.acceptsSupport());
        this.visibility = entity.getVisibility();
        this.img = locked ? List.of() : entity.getImg().stream()
                .map(image -> new Photo(image.getId(), image.displayUrl(entity))).toList();
        this.registerTime = entity.getRegisterTime();
    }
}
