package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.component.BoardPublisher;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.service.BoardService;
import spring.study.common.component.ImageFiles;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardImgApiFacade {
    private final BoardService boardService;
    private final BoardPublisher publisher;
    private final ImageS3Service imageS3Service;
    private final VisibilityAccessPolicy visibility;

    public ResponseEntity<byte[]> paidPhoto(Long boardId, Long imageId, Member viewer) {
        Board board = boardService.forPhoto(boardId, viewer);
        if (!board.isPaid() || !visibility.canViewBoard(board, viewer)) return ResponseEntity.notFound().build();
        BoardImg photo = board.getImg().stream().filter(image -> imageId.equals(image.getId())).findFirst().orElse(null);
        if (photo == null) return ResponseEntity.notFound().build();
        String key = photo.getImgSrc();
        if (!key.matches("private/paid-board/[a-f0-9-]{36}\\.(jpg|jpeg|png|gif)")) return ResponseEntity.notFound().build();
        MediaType type = key.endsWith(".png") ? MediaType.IMAGE_PNG : key.endsWith(".gif") ? MediaType.IMAGE_GIF : MediaType.IMAGE_JPEG;
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(type).body(imageS3Service.readPaidPhoto(photo));
        } catch (IOException | software.amazon.awssdk.core.exception.SdkException unavailable) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }

    public ResponseEntity<Map<String, Object>> imageSave(List<MultipartFile> files, Long id, Member member) {
        String problem = switch (ImageFiles.check(files)) {
            case EMPTY -> "이미지 파일이 없습니다";
            case TOO_MANY -> "최대 이미지 갯수를 초과하였습니다";
            case UNSUPPORTED -> "지원하지 않는 파일 형식";
            case OK -> null;
        };
        if (problem != null) {
            return ApiResponses.badRequest(Map.of("result", -99, "message", problem));
        }

        Board board = boardService.findById(id);

        if (!VisibilityAccessPolicy.isOwnerOrAdmin(board.getMember(), member)) {
            return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of(
                    "result", -403,
                    "message", "본인 게시글에만 이미지를 추가할 수 있습니다"
            ));
        }

        try {
            publisher.addPhotos(board, files);
        } catch (Exception e) {
            log.error("게시글 사진을 추가하지 못했습니다", e);
            return ApiResponses.status(HttpStatus.INTERNAL_SERVER_ERROR, Map.of(
                    "result", -1,
                    "message", "오류가 발생하였습니다"
            ));
        }

        return ApiResponses.ok(Map.of(
                "result", files.size()
        ));
    }
}
