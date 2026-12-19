package spring.study.account.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import spring.study.account.facade.AccountViewFacade;

@Controller
@RequiredArgsConstructor
@RequestMapping("/account")
public class AccountViewController {
    private final AccountViewFacade facade;

    @GetMapping
    public String account(
            Model model,
            @RequestParam(value = "tranAccount", required = false) String tranAccount,
            @RequestParam(value = "tranName", required = false) String tranName) {
        return facade.account(model, tranAccount, tranName);
    }

    @GetMapping("/transfer")
    public String transfer(Model model, @RequestParam String email, RedirectAttributes redirectAttributes) {
        return facade.transfer(model, email, redirectAttributes);
    }

    @GetMapping("/transactions")
    public String transactions(Model model, @RequestParam String account) {
        return facade.transactions(model, account);
    }
}
