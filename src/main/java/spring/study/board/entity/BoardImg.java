package spring.study.board.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.util.StringUtils;

import java.io.Serializable;
import java.util.Locale;
import java.util.UUID;

@NoArgsConstructor
@Getter
@Setter
@Entity
public class BoardImg implements Serializable {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @NotNull
    private String imgSrc;

    @JsonIgnore
    @Column(name = "photo_key", length = 32, updatable = false)
    private byte[] photoKey;

    @JsonIgnore
    @JoinColumn(name = "board_id")
    @ManyToOne
    private Board board;

    @Builder
    public BoardImg(Long id, String imgSrc, Board board) {
        this.id = id;
        this.imgSrc = imgSrc;
        this.board = board;
    }

    public void addBoard(Board board) {
        this.board = board;
        board.getImg().add(this);
    }

    public String displayUrl(Board post) {
        return post.isPaid() ? "/api/boardImg/paid/" + post.getId() + "/" + id : imgSrc;
    }

    public static String paidObjectKey(String filename) {
        return "private/paid-board/" + UUID.randomUUID() + "." + StringUtils.getFilenameExtension(filename).toLowerCase(Locale.ROOT);
    }
}
