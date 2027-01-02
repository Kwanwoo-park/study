package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.component.BoardDetailReader;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.dto.BoardSearchCard;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.service.BoardService;
import spring.study.common.component.PageQueries;
import spring.study.common.service.JwtManager;
import spring.study.common.web.MemberNavigation;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.playground.component.RooftopRoom;

import java.util.List;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class BoardViewFacade {
    private final BoardService boardService;
    private final JwtManager jwtManager;
    private final BoardDetailReader details;
    private final RooftopRoom rooftop;

    public String getBoardListPage(Model model, Integer page, Integer size) {
        Member member = jwtManager.getLoginMember();
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/all";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout();
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("resultMap", boardService.findAll(page, size));
        model.addAttribute("member", member);

        return "board/list";
    }

    public void searchResults(Model model, Member viewer, String query, boolean savedOnly, BoardSearchGroup group, int page) {
        int index = group != null && PageQueries.validOffset(page, BoardService.SEARCH_PAGE_SIZE) ? page : 0;
        model.addAttribute("group", group);
        model.addAttribute("page", index);
        if (query.isEmpty() && !savedOnly) {
            model.addAttribute("searchMessage", "본문, 작성자, 댓글 또는 답글의 검색어를 입력해 주세요.");
            return;
        }
        List<BoardSearchCard> cards = boardService.searchCards(viewer, query, savedOnly, group, index);
        model.addAttribute("cards", cards);
        if (cards.isEmpty()) model.addAttribute("searchMessage", "검색 결과가 없습니다.");
    }

    public String mainPage(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/main";

        model.addAttribute("rooftopCount", rooftop.size());
        MemberNavigation.addTo(model, member);

        return "board/main";
    }

    public String getBoardWritePage(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/write";

        model.addAttribute("name", member.getName());
        MemberNavigation.addTo(model, member);

        model.addAttribute("draftOwnerId", member.getId());
        return "board/write";
    }

    public String getBoardViewPage(Model model, BoardRequestDto boardRequestDto) {
        Member member = jwtManager.getLoginMember();
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/view?id=" + boardRequestDto.getId();

        BoardDetailReader.Detail detail;
        try {
            Optional<BoardDetailReader.Detail> found = details.find(boardRequestDto.getId(), member);
            if (found.isEmpty()) return "redirect:/member/detail?email=" + member.getEmail();
            detail = found.get();
        } catch (AccessDeniedException denied) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, denied.getMessage(), denied);
        }

        model.addAttribute("board", detail.board());
        model.addAttribute("boardImages", detail.board().getImg());
        model.addAttribute("like", detail.liked());
        model.addAttribute("reaction", detail.reaction());
        model.addAttribute("favoriteCount", detail.favoriteCount());
        model.addAttribute("commentCount", detail.commentCount());
        model.addAttribute("bookmarked", detail.bookmarked());
        model.addAttribute("member", member.getEmail());
        model.addAttribute("isAdmin", member.getRole() == Role.ADMIN);
        MemberNavigation.addTo(model, member);
        model.addAttribute("previous", detail.neighbors().previous());
        model.addAttribute("next", detail.neighbors().next());
        return "board/view";
    }
}
