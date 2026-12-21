package spring.study.forbidden.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class ForbiddenViewController {
    @GetMapping("/forbidden/list")
    public String redirectToReports() {
        return "redirect:/report?targetType=FORBIDDEN_WORD";
    }
}
