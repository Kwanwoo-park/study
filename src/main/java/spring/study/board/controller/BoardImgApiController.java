package spring.study.board.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.util.DisconnectedClientHelper;
import software.amazon.awssdk.core.exception.SdkException;
import spring.study.board.facade.BoardImgApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@Slf4j
@RestController
@RequestMapping("/api/boardImg")
public class BoardImgApiController {
    private static final long STREAM_TIMEOUT_MS = Duration.ofMinutes(10).toMillis();
    private final BoardImgApiFacade boardImgApiFacade;
    private final JwtManager jwtManager;

    @GetMapping("/paid/{boardId}/{imageId}")
    public ResponseEntity<StreamingResponseBody> paidPhoto(@PathVariable Long boardId, @PathVariable Long imageId,
                                                            HttpServletRequest request) {
        prepareStream(request);
        return boardImgApiFacade.paidPhoto(boardId, imageId, jwtManager.requireMember());
    }

    @GetMapping("/video/{boardId}/{imageId}.{extension:mp4|mov}")
    public ResponseEntity<StreamingResponseBody> video(@PathVariable Long boardId, @PathVariable Long imageId,
                                                        @PathVariable String extension, HttpServletRequest request) {
        prepareStream(request);
        return boardImgApiFacade.video(boardId, imageId, extension, jwtManager.requireMember(),
                request.getHeader("Range"), "HEAD".equals(request.getMethod()));
    }

    private void prepareStream(HttpServletRequest request) {
        // A large download on a mobile network can outlast the normal MVC timeout.
        var async = WebAsyncUtils.getAsyncManager(request).getAsyncWebRequest();
        if (async != null) async.setTimeout(STREAM_TIMEOUT_MS);
    }

    @ExceptionHandler({IOException.class, SdkException.class})
    public void mediaUnavailable(Exception failure, HttpServletResponse response) {
        if (DisconnectedClientHelper.isClientDisconnectedException(failure)) return;
        log.warn("게시글 첨부 파일 전송 실패 ({})", failure.getClass().getSimpleName());
        if (response.isCommitted()) return;
        // Do not return a successful empty video or append JSON to a partial stream.
        response.resetBuffer();
        response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
        response.setHeader(HttpHeaders.CONTENT_RANGE, null);
        response.setContentLength(0);
    }

    @PostMapping("/save")
    public ResponseEntity<Map<String, Object>> boardImgSave(
            @RequestParam Long id,
            @RequestPart("file") List<MultipartFile> file) {
        Member member = jwtManager.requireMember();
        return boardImgApiFacade.imageSave(file, id, member);
    }
}
