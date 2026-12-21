package spring.study.board.dto;

import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;

@Getter
@Setter
@NoArgsConstructor
public class BoardRequestDto {
    private Long id;
    private String content;
    private String publishId;
    private boolean draft;
    private java.time.LocalDateTime publishAt;
    private Member member;
    private CommonVisibility visibility;
    private long price;
    private String preview;
    private String payoutAccount;

    @Builder
    public BoardRequestDto(Long id, String content, Member member, CommonVisibility visibility) {
        this.id = id;
        this.content = content;
        this.member = member;
        this.visibility = visibility;
    }

    public Board toEntity() {
        Board board = Board.builder()
                .content(content)
                .member(member)
                .visibility(visibility)
                .build();
        board.setPublishId(publishId);
        if (price > 0) {
            board.setPrice(price);
            board.setPreview(preview);
            board.setPayoutAccount(payoutAccount);
        }
        if (draft || publishAt != null) {
            board.setPublication(publishAt == null ? "DRAFT" : "SCHEDULED");
            board.setReleaseAt(publishAt);
        }
        return board;
    }
}
