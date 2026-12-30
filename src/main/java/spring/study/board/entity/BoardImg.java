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
    private static final String VIDEO_FOLDER = "private/board-video/";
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
        if (isVideo()) return previewUrl(post.getId(), id, imgSrc);
        return post.isPaid() ? "/api/boardImg/paid/" + post.getId() + "/" + id : imgSrc;
    }

    public static String previewUrl(Long boardId, Long imageId, String source) {
        if (source == null || !source.startsWith(VIDEO_FOLDER)) return source;
        return "/api/boardImg/video/" + boardId + "/" + imageId + "." + StringUtils.getFilenameExtension(source);
    }

    @JsonIgnore
    public boolean isVideo() {
        return imgSrc != null && imgSrc.startsWith(VIDEO_FOLDER);
    }

    @JsonIgnore
    public boolean isChunkedPhoto() {
        return imgSrc != null && imgSrc.startsWith("private/paid-board/blocks/");
    }

    public static String videoObjectKey(String filename, long size) {
        // The validated original length lets a range request skip an extra S3 HEAD.
        return VIDEO_FOLDER + UUID.randomUUID() + "/" + size + "." + StringUtils.getFilenameExtension(filename).toLowerCase(Locale.ROOT);
    }

    public long videoSize() {
        if (!isVideo()) throw new IllegalStateException("동영상이 아닙니다.");
        return Long.parseLong(imgSrc.substring(imgSrc.lastIndexOf('/') + 1, imgSrc.lastIndexOf('.')));
    }

    public static String paidObjectKey(String filename) {
        return paidObjectKey(filename, false);
    }

    public static String paidObjectKey(String filename, boolean chunked) {
        return "private/paid-board/" + (chunked ? "blocks/" : "") + UUID.randomUUID() + "."
                + StringUtils.getFilenameExtension(filename).toLowerCase(Locale.ROOT);
    }
}
