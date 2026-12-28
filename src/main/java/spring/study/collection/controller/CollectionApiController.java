package spring.study.collection.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.collection.dto.CollectionRequestDto;
import spring.study.collection.facade.CollectionApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

import java.util.List;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/collection")
public class CollectionApiController {
    private final CollectionApiFacade facade;
    private final JwtManager jwtManager;

    @GetMapping("/load")
    public ResponseEntity<?> getBoard(@RequestParam(defaultValue = "0", name = "cursor") int cursor,
                                      @RequestParam(defaultValue = "30", name = "limit") int limit,
                                      @RequestParam(defaultValue = "") String query) {
        Member member = jwtManager.requireMember();
        return facade.load(cursor, limit, query, member);
    }

    @GetMapping("/check")
    public ResponseEntity<?> check() {
        Member member = jwtManager.requireMember();
        return facade.check(member);
    }

    @PostMapping("/save/collection")
    public ResponseEntity<?> saveCollection(@RequestBody CollectionRequestDto dto) {
        Member member = jwtManager.requireMember();
        return facade.save(dto, member);
    }

    @PostMapping("/save/img")
    public ResponseEntity<?> saveImg(@RequestPart MultipartFile file) {
        jwtManager.requireMember();
        return facade.saveImage(file);
    }

    @DeleteMapping("/delete")
    public ResponseEntity<?> deleteCollection(@RequestBody List<Long> id) {
        Member member = jwtManager.requireMember();
        return facade.delete(id, member);
    }
}
