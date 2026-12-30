package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import spring.study.aws.service.ImageS3Service;
import spring.study.board.component.BoardPublisher;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.service.BoardService;
import spring.study.common.component.BusinessResponse;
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

    public ResponseEntity<StreamingResponseBody> paidPhoto(Long boardId, Long imageId, Member viewer) {
        Board board = boardService.forPhoto(boardId, viewer);
        if (!board.isPaid() || !visibility.canViewBoard(board, viewer)) return ResponseEntity.notFound().build();
        BoardImg photo = board.getImg().stream().filter(image -> imageId.equals(image.getId())).findFirst().orElse(null);
        if (photo == null) return ResponseEntity.notFound().build();
        String key = photo.getImgSrc();
        if (!key.matches("private/paid-board/(blocks/)?[a-f0-9-]{36}\\.(jpg|jpeg|png|gif)")) return ResponseEntity.notFound().build();
        MediaType type = key.endsWith(".png") ? MediaType.IMAGE_PNG : key.endsWith(".gif") ? MediaType.IMAGE_GIF : MediaType.IMAGE_JPEG;
        var response = ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(type);
        if (photo.isChunkedPhoto()) {
            return response.body(output -> imageS3Service.streamPhoto(photo, output));
        }
        try {
            byte[] content = imageS3Service.readPaidPhoto(photo);
            return response.contentLength(content.length).body(output -> output.write(content));
        } catch (IOException | software.amazon.awssdk.core.exception.SdkException unavailable) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).build();
        }
    }

    public ResponseEntity<StreamingResponseBody> video(Long boardId, Long imageId, String extension, Member viewer,
                                                        String range, boolean head) {
        Board board = boardService.forPhoto(boardId, viewer);
        if (!visibility.canViewBoard(board, viewer)) return ResponseEntity.notFound().build();
        BoardImg video = board.getImg().stream()
                .filter(item -> imageId.equals(item.getId()) && item.isVideo())
                .filter(item -> item.getImgSrc().endsWith("." + extension))
                .findFirst().orElse(null);
        if (video == null) return ResponseEntity.notFound().build();

        long size = video.videoSize();
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl(CacheControl.noStore());
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        headers.set("X-Content-Type-Options", "nosniff");
        VideoRange bytes;
        try {
            bytes = VideoRange.parse(head ? null : range, size);
        } catch (IllegalArgumentException invalid) {
            headers.set(HttpHeaders.CONTENT_RANGE, "bytes */" + size);
            return BusinessResponse.VIDEO_RANGE.expected(ResponseEntity.status(416).headers(headers).build());
        }
        headers.setContentType(MediaType.parseMediaType("mov".equals(extension) ? "video/quicktime" : "video/mp4"));
        headers.setContentLength(bytes.length());
        if (head) return ResponseEntity.ok().headers(headers).build();

        if (range != null) headers.set(HttpHeaders.CONTENT_RANGE, bytes.contentRange(size));
        HttpStatus status = range == null ? HttpStatus.OK : HttpStatus.PARTIAL_CONTENT;
        return ResponseEntity.status(status).headers(headers)
                .body(output -> imageS3Service.streamVideo(video, bytes.start(), bytes.end(), output));
    }

    private record VideoRange(long start, long end) {
        static VideoRange parse(String header, long size) {
            if (header == null) return new VideoRange(0, size - 1);
            List<HttpRange> ranges = HttpRange.parseRanges(header);
            if (ranges.size() != 1) throw new IllegalArgumentException();

            HttpRange range = ranges.get(0);
            long start = range.getRangeStart(size);
            long end = range.getRangeEnd(size);
            if (start < 0 || start > end || end >= size) throw new IllegalArgumentException();
            return new VideoRange(start, end);
        }

        long length() {
            return end - start + 1;
        }

        String contentRange(long size) {
            return "bytes " + start + "-" + end + "/" + size;
        }
    }

    public ResponseEntity<Map<String, Object>> imageSave(List<MultipartFile> files, Long id, Member member) {
        Board board = boardService.findById(id);

        if (!VisibilityAccessPolicy.isOwnerOrAdmin(board.getMember(), member)) {
            return ApiResponses.status(HttpStatus.FORBIDDEN, Map.of(
                    "result", -403,
                    "message", "본인 게시글에만 사진이나 동영상을 추가할 수 있습니다."
            ));
        }

        String problem = BoardPublisher.attachmentError(files);
        if (problem != null) {
            return BusinessResponse.INVALID_INPUT.expected(ApiResponses.badRequest(Map.of("result", -99, "message", problem)));
        }
        try {
            publisher.addMedia(board, files);
        } catch (Exception e) {
            log.error("게시글 첨부 파일을 추가하지 못했습니다", e);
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
