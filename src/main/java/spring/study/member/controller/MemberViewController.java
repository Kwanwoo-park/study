package spring.study.member.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.facade.MemberViewFacade;

@RequiredArgsConstructor
@Controller
@RequestMapping("/member")
public class MemberViewController {
    private final MemberViewFacade facade;

    @GetMapping("/login")
    public String login(
            Model model,
            @RequestParam(value = "error", required = false) String error,
            @RequestParam(value = "exception", required = false) String exception,
            @RequestParam(value = "url", required = false) String url) {
        return facade.login(model, error, exception, url);
    }

    @GetMapping("/detail")
    public String detail(@RequestParam String email, Model model) {
        return facade.detail(email, model);
    }

    @GetMapping("/find")
    public String find() {
        return facade.find();
    }

    @GetMapping("/findByEmail")
    public String findByEmail() {
        return facade.findByEmail();
    }

    @GetMapping("/findByInfo")
    public String findByInfo() {
        return facade.findByInfo();
    }

    @GetMapping("/updatePassword")
    public String updatePassword(Model model) {
        return facade.updatePassword(model);
    }

    @GetMapping("/updatePhone")
    public String updatePhone(Model model) {
        return facade.updatePhone(model);
    }

    @GetMapping("/updatePassword/{email}")
    public String updatePassword(@PathVariable String email, Model model) throws Exception {
        return facade.updatePassword(email, model);
    }

    @GetMapping("/withdrawal")
    public String withdrawal(Model model) {
        return facade.withdrawal(model);
    }

    @GetMapping("/search")
    public String memberFind(Model model) {
        return facade.memberFind(model);
    }

    @GetMapping("/search/detail")
    public String memberDetail(Model model,
                               MemberRequestDto memberRequestDto,
                               @RequestParam(value = "source", required = false) String source) {
        return facade.memberDetail(model, memberRequestDto, source);
    }
}
