package spring.study.common.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.facade.BoardViewFacade;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.dto.SearchScope;
import spring.study.member.entity.Member;

@Controller
@RequiredArgsConstructor
public class SearchViewController {
    private final JwtManager auth;
    private final BoardViewFacade boards;

    @GetMapping({"/search", "/board/search", "/member/search"})
    public String search(@RequestParam(defaultValue = "") String query,
                         @RequestParam(defaultValue = "") String name,
                         @RequestParam(required = false) SearchScope scope,
                         @RequestParam(defaultValue = "false") boolean savedOnly,
                         @RequestParam(required = false) BoardSearchGroup group,
                         @RequestParam(defaultValue = "0") int page,
                         HttpServletRequest request, HttpServletResponse response,
                         Model model, RedirectAttributes redirect) {
        Member viewer = auth.getLoginMember();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (viewer == null) {
            String params = request.getQueryString();
            redirect.addAttribute("url", path + (params == null ? "" : "?" + params));
            return "redirect:/member/login";
        }
        response.setHeader("Cache-Control", "no-store");
        if (savedOnly) scope = SearchScope.SAVED;
        if (scope == null) {
            scope = switch (path) {
                case "/board/search" -> SearchScope.BOARD;
                case "/member/search" -> SearchScope.MEMBER;
                default -> SearchScope.ALL;
            };
        }
        if (scope == SearchScope.MEMBER && query.isBlank()) query = name;
        query = query.strip();
        boolean posts = scope == SearchScope.BOARD || scope == SearchScope.SAVED;
        int maxLength = scope.maxLength();
        MemberNavigation.addTo(model, viewer);
        model.addAttribute("query", query);
        model.addAttribute("scope", scope.name());
        model.addAttribute("scopes", SearchScope.values());
        model.addAttribute("maxLength", maxLength);
        model.addAttribute("posts", posts);
        if (query.length() > maxLength) {
            model.addAttribute("searchMessage", "검색어는 " + maxLength + "자 이내로 입력해 주세요.");
        } else if (posts) {
            boards.searchResults(model, viewer, query, scope == SearchScope.SAVED, group, page);
        }
        return "search/index";
    }
}
