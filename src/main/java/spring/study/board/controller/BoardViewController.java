package spring.study.board.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.facade.BoardViewFacade;

@RequiredArgsConstructor
@Controller
@RequestMapping("/board")
public class BoardViewController {
    private final BoardViewFacade facade;

    @GetMapping("/bookmarks")
    public String bookmarks() {
        return "redirect:/studio#folders";
    }

    @GetMapping("/all")
    public String getBoardListPage(
            Model model,
            @RequestParam(required = false, defaultValue = "0") Integer page,
            @RequestParam(required = false, defaultValue = "5") Integer size) {
        return facade.getBoardListPage(model, page, size);
    }

    @GetMapping("/main")
    public String mainPage(@RequestParam(defaultValue = "") String query,
                           @RequestParam(defaultValue = "false") String savedOnly,
                           Model model, RedirectAttributes redirect) {
        boolean saved = "true".equals(savedOnly);
        if (!query.isBlank() || saved) {
            if (!query.isBlank()) redirect.addAttribute("query", query.strip());
            redirect.addAttribute("scope", saved ? "SAVED" : "BOARD");
            return "redirect:/search";
        }
        return facade.mainPage(model);
    }

    @GetMapping("/write")
    public String getBoardWritePage(Model model) {
        return facade.getBoardWritePage(model);
    }

    @GetMapping("/view")
    public String getBoardViewPage(Model model, BoardRequestDto boardRequestDto) {
        return facade.getBoardViewPage(model, boardRequestDto);
    }
}
