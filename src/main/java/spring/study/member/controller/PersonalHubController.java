package spring.study.member.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import spring.study.common.service.JwtManager;
import spring.study.member.facade.PersonalHubFacade;

@RestController
@RequiredArgsConstructor
public class PersonalHubController {
    private final JwtManager auth;
    private final PersonalHubFacade hub;

    @GetMapping("/api/member/hub")
    public ResponseEntity<?> load(@RequestParam(defaultValue = "") String query,
                                  @RequestParam(defaultValue="ALL") spring.study.member.dto.SearchScope scope,
                                  HttpServletRequest request) {
        var viewer = auth.getLoginMember(request);
        if (viewer == null) return ResponseEntity.status(401).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(scope==spring.study.member.dto.SearchScope.ALL ? hub.load(viewer,query) : hub.load(viewer,query,scope));
    }
}
