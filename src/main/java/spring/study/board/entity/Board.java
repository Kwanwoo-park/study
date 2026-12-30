package spring.study.board.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import org.hibernate.annotations.BatchSize;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import spring.study.common.entity.BasetimeEntity;
import spring.study.common.entity.CommonVisibility;
import spring.study.comment.entity.Comment;
import spring.study.favorite.entity.Favorite;
import spring.study.member.entity.Member;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Setter
@Entity(name = "board")
@org.hibernate.annotations.SQLRestriction("publication = 'LIVE'")
@Table(indexes = {
        @Index(name = "idx_board_due", columnList = "publication,release_at,board_id"),
        @Index(name = "idx_board_feed", columnList = "register_time,board_id"),
        @Index(name = "idx_board_profile", columnList = "member_id,register_time,board_id")
}, uniqueConstraints = @UniqueConstraint(name = "uk_board_member_publish_id", columnNames = {"member_id", "publish_id"}))
public class Board extends BasetimeEntity implements Serializable {
    @Serial
    private static final long serialVersionUID = 2L;
    public static final int CONTENT_LIMIT = 8_000;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "board_id")
    private Long id;

    @JsonIgnore
    @Column(name = "publish_id", length = 36)
    private String publishId;

    @JsonIgnore
    @Column(nullable = false, length = 12, columnDefinition = "varchar(12) default 'LIVE'")
    private String publication = "LIVE";

    @JsonIgnore
    private java.time.LocalDateTime releaseAt;

    @Column(name = "content", columnDefinition = "TEXT")
    @NotNull
    private String content;

    @Column(nullable = false, columnDefinition = "bigint default 0", updatable = false)
    private long price;

    @Column(length = 80, updatable = false)
    private String preview;

    @JsonIgnore
    @Column(name = "payout_account", length = 32, updatable = false)
    private String payoutAccount;

    public boolean isPaid() {
        return price > 0;
    }

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(
            name = "visibility",
            nullable = false,
            length = 20,
            columnDefinition = "varchar(20) default 'PUBLIC'"
    )
    private CommonVisibility visibility = CommonVisibility.PUBLIC;

    @JsonIgnore
    @JoinColumn(name = "member_id")
    @ManyToOne
    private Member member;

    @JsonIgnore
    @OneToMany(mappedBy = "board")
    private List<Favorite> favorites = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "board")
    private List<Comment> comment = new ArrayList<>();

    @JsonIgnore
    @OneToMany(mappedBy = "board", fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    @BatchSize(size = 50)
    private List<BoardImg> img = new ArrayList<>();

    @Builder
    public Board(Long id, String title, String content, int readCnt, Member member, CommonVisibility visibility) {
        this.id = id;
        this.content = content;
        this.member = member;
        this.visibility = visibility == null ? CommonVisibility.PUBLIC : visibility;
    }

    public void addMember(Member member) {
        this.member = member;
        member.getBoard().add(this);
    }

    public void addFavorite(Favorite favorite) {
        favorite.addBoard(this);
    }

    public void addComment(Comment comment) {
        comment.addBoard(this);
    }

    public void addImg(BoardImg boardImg) {
        boardImg.addBoard(this);
    }

    public void changeContent(String content) {
        this.content = content;
    }

    public void changeVisibility(CommonVisibility visibility) {
        if (visibility != null) {
            this.visibility = visibility;
        }
    }

    public void removeComment(Comment cmt) {
        for (Comment c : comment) {
            if (c.getId().equals(cmt.getId())) {
                comment.remove(c);
                break;
            }
        }
    }

    public void removeFavorite(Favorite favorite) {
        for (Favorite f : favorites) {
            if (f.getId().equals(favorite.getId())) {
                favorites.remove(f);
                break;
            }
        }
    }
}
