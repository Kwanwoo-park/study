package spring.study.board.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.dto.BoardSearchGroup;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardBookmarkService;
import spring.study.board.service.BoardService;
import spring.study.comment.service.CommentService;
import spring.study.common.component.DailyQuotes;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.web.MemberNavigation;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.playground.component.RooftopRoom;

import java.util.List;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class BoardViewFacade {
    private final BoardService boardService;
    private final JwtManager jwtManager;
    private final FavoriteService favoriteService;
    private final CommentService commentService;
    private final FollowService followService;
    private final VisibilityAccessPolicy visibilityPolicy;
    private final BoardBookmarkService bookmarkService;
    private final RooftopRoom rooftop;
    private final DailyQuotes quotes;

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

    public String searchPage(Model model, Member viewer, String query, boolean savedOnly, BoardSearchGroup group, int page) {
        int index = group != null && page >= 0 && page <= Integer.MAX_VALUE / 10 ? page : 0;
        MemberNavigation.addTo(model, viewer);
        model.addAttribute("query", query);
        model.addAttribute("savedOnly", savedOnly);
        model.addAttribute("group", group);
        model.addAttribute("page", index);
        if (query.length() > 255) {
            model.addAttribute("searchMessage", "검색어는 255자 이내로 입력해 주세요.");
        } else if (query.isEmpty() && !savedOnly) {
            model.addAttribute("searchMessage", "검색어를 입력하거나 저장한 글만 선택해 주세요.");
        } else {
            var cards = boardService.searchCards(viewer, query, savedOnly, group, index);
            model.addAttribute("cards", cards);
            if (cards.isEmpty()) model.addAttribute("searchMessage", "검색 결과가 없습니다.");
        }
        return "board/search";
    }

    public String mainPage(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/main";

        model.addAttribute("rooftopCount", rooftop.size());
        model.addAttribute("quote", quotes.today());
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

        if (boardService.existBoard(boardRequestDto.getId())) {
            Board board = boardService.findById(boardRequestDto.getId());
            boolean includePrivate = isOwnerOrFollower(member, board.getMember());

            if (!visibilityPolicy.canViewBoard(board, member, includePrivate)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "비공개 게시물입니다.");
            }

            long[] ids = boardService.getBoardIdList(boardRequestDto.getId(), board.getMember(), includePrivate);

            model.addAttribute("board", board);
            model.addAttribute("boardImages", List.copyOf(board.getImg()));
            model.addAttribute("like", favoriteService.existFavorite(member, board));
            model.addAttribute("favoriteCount", favoriteService.countFavorites(board));
            model.addAttribute("commentCount", commentService.countComments(board));
            model.addAttribute("bookmarked", bookmarkService.contains(member, board.getId()));
            model.addAttribute("member", member.getEmail());
            MemberNavigation.addTo(model, member);
            model.addAttribute("previous", ids[0]);
            model.addAttribute("next", ids[1]);
        } else {
            return "redirect:/member/detail?email="+member.getEmail();
        }

        return "board/view";
    }

    private boolean isOwnerOrFollower(Member viewer, Member author) {
        if (viewer == null || author == null || viewer.getId() == null || author.getId() == null) {
            return false;
        }

        return viewer.getId().equals(author.getId()) || followService.existFollow(viewer, author);
    }
}
