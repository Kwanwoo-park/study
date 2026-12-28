package spring.study.member.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.facade.PersonalHubApiFacade;

@RestController
@RequiredArgsConstructor
public class PersonalHubController {
    private final JwtManager auth;
    private final PersonalHubApiFacade hub;

    @GetMapping("/api/member/hub")
    public ResponseEntity<?> load(@RequestParam(defaultValue = "") String query,
                                  @RequestParam(defaultValue="ALL") spring.study.member.dto.SearchScope scope) {
        Member viewer = auth.getLoginMember();
        if (viewer == null) return ResponseEntity.status(401).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(scope==spring.study.member.dto.SearchScope.ALL ? hub.load(viewer,query) : hub.load(viewer,query,scope));
    }
}
