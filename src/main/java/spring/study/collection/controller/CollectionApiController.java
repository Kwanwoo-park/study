package spring.study.collection.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.collection.dto.CollectionRequestDto;
import spring.study.collection.facade.CollectionFacade;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

import java.util.List;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/collection")
@Slf4j
public class CollectionApiController {
    private final CollectionFacade facade;
    private final JwtManager jwtManager;
    private final CommonFacade commonFacade;

    @GetMapping("/load")
    public ResponseEntity<?> getBoard(@RequestParam(defaultValue = "0", name = "cursor") int cursor,
                                      @RequestParam(defaultValue = "30", name = "limit") int limit,
                                      @RequestParam(defaultValue = "") String query,
                                      HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return facade.load(cursor, limit, query, member);
    }

    @GetMapping("/check")
    public ResponseEntity<?> check(HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return facade.check(member);
    }

    @PostMapping("/save/collection")
    public ResponseEntity<?> saveCollection(@RequestBody CollectionRequestDto dto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return facade.save(dto, member);
    }

    @PostMapping("/save/img")
    public ResponseEntity<?> saveImg(@RequestPart MultipartFile file, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return facade.saveImage(file);
    }

    @DeleteMapping("/delete")
    public ResponseEntity<?> deleteCollection(@RequestBody List<Long> id, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null) return commonFacade.unauthorized();

        return facade.delete(id, member);
    }
}
