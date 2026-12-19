package spring.study.forbidden.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.forbidden.dto.ForbiddenRequestDto;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.facade.ForbiddenFacade;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/forbidden/word")
public class ForbiddenApiController {
    private final JwtManager jwtManager;
    private final ForbiddenFacade forbiddenFacade;

    @GetMapping("/search")
    public ResponseEntity<?> forbiddenWordSearch(@RequestParam String word) {
        jwtManager.requireMember();
        return forbiddenFacade.search(word);
    }

    @GetMapping("/proposal")
    public ResponseEntity<?> searchProposals() {
        jwtManager.requireMember();
        return forbiddenFacade.getStatus(Status.PROPOSAL);
    }

    @GetMapping("/examine")
    public ResponseEntity<?> searchUnderReview() {
        jwtManager.requireMember();
        return forbiddenFacade.getStatus(Status.EXAMINE);
    }

    @GetMapping("/approval")
    public ResponseEntity<?> searchApproved() {
        jwtManager.requireMember();
        return forbiddenFacade.getStatus(Status.APPROVAL);
    }

    @PostMapping("/apply")
    public ResponseEntity<?> forbiddenWordApply(@RequestBody ForbiddenRequestDto requestDto) {
        jwtManager.requireMember();
        return forbiddenFacade.wordApply(requestDto);
    }

}
