package spring.study.board.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.board.facade.BoardImgApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/boardImg")
public class BoardImgApiController {
    private final BoardImgApiFacade boardImgApiFacade;
    private final JwtManager jwtManager;

    @GetMapping("/paid/{boardId}/{imageId}")
    public ResponseEntity<byte[]> paidPhoto(@PathVariable Long boardId, @PathVariable Long imageId) {
        return boardImgApiFacade.paidPhoto(boardId, imageId, jwtManager.requireMember());
    }

    @PostMapping("/save")
    public ResponseEntity<Map<String, Object>> boardImgSave(
            @RequestParam Long id,
            @RequestPart("file") List<MultipartFile> file) {
        Member member = jwtManager.requireMember();
        return boardImgApiFacade.imageSave(file, id, member);
    }
}
