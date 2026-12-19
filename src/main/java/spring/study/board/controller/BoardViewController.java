package spring.study.board.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.facade.BoardBookmarkFacade;
import spring.study.board.facade.BoardViewFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;

@RequiredArgsConstructor
@Controller
@RequestMapping("/board")
public class BoardViewController {
    private final BoardViewFacade facade;
    private final BoardBookmarkFacade bookmarkFacade;
    private final JwtManager jwtManager;

    @GetMapping("/bookmarks")
    public String bookmarks(@RequestParam(defaultValue = "0") int page, Model model,
                            HttpServletResponse response) {
        Member member = jwtManager.getLoginMember();
        if (member == null) return "redirect:/member/login?url=/board/bookmarks";
        response.setHeader("Cache-Control", "no-store");
        return bookmarkFacade.view(model, member, page);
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
            if (saved) redirect.addAttribute("savedOnly", true);
            return "redirect:/board/search";
        }
        return facade.mainPage(model);
    }

    @GetMapping("/search")
    public String searchPage(@RequestParam(defaultValue = "") String query,
                             @RequestParam(defaultValue = "false") String savedOnly,
                             @RequestParam(required = false) BoardSearchGroup group,
                             @RequestParam(defaultValue = "0") int page, HttpServletResponse response,
                             Model model, HttpServletRequest request, RedirectAttributes redirect) {
        Member member = jwtManager.getLoginMember();
        if (member == null) {
            String queryString = request.getQueryString();
            redirect.addAttribute("url", queryString == null ? "/board/search" : "/board/search?" + queryString);
            return "redirect:/member/login";
        }
        response.setHeader("Cache-Control", "no-store");
        return facade.searchPage(model, member, query.strip(), "true".equals(savedOnly), group, page);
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
