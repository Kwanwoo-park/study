package spring.study.admin.controller;

import spring.study.admin.config.AdminSessionCheck;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import spring.study.admin.facade.AdminFileApiFacade;
import spring.study.member.entity.Member;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/admin/files")
@PreAuthorize("hasRole('ADMIN')")
public class AdminFileController {
    private final AdminFileApiFacade adminFileApiFacade;

    @GetMapping("/csrf")
    public ResponseEntity<?> csrf(CsrfToken token) {
        return adminFileApiFacade.csrf(token);
    }

    @GetMapping({"", "/"})
    public ResponseEntity<?> list(@RequestParam(defaultValue = "0") int page) {
        return adminFileApiFacade.list(page);
    }

    @AdminSessionCheck.Required
    @PostMapping(value = {"", "/"}, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@RequestParam("file") MultipartFile file, @AuthenticationPrincipal Member member) {
        return adminFileApiFacade.upload(file, member);
    }

    @AdminSessionCheck.Required(recent = true)
    @GetMapping("/{id}/download")
    public ResponseEntity<?> download(@PathVariable String id) {
        return adminFileApiFacade.download(id);
    }
}
