package spring.study.board.facade;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.dto.BoardRequestDto;
import spring.study.board.entity.Board;
import spring.study.comment.service.CommentService;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.service.FollowService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.board.service.BoardService;
import spring.study.board.service.BoardBookmarkService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final VisibilityAccessPolicy visibilityAccessPolicy;
    private final BoardBookmarkService bookmarkService;

    public String getBoardListPage(Model model, Integer page, Integer size, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/all";

        if (member.getRole() != Role.ADMIN) {
            jwtManager.logout(request);
            return "redirect:/member/login?error=true&exception=Wrong Accept";
        }

        model.addAttribute("resultMap", boardService.findAll(page, size));
        model.addAttribute("member", member);

        return "board/list";
    }

    public String mainPage(Model model, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/main";

        model.addAttribute("profile", member.getProfile());
        model.addAttribute("email", member.getEmail());

        return "board/main";
    }

    public String getBoardWritePage(Model model, HttpServletRequest request){
        Member member = jwtManager.getLoginMember(request);
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/write";

        model.addAttribute("name", member.getName());
        model.addAttribute("profile", member.getProfile());
        model.addAttribute("email", member.getEmail());

        model.addAttribute("draftOwnerId", member.getId());
        return "board/write";
    }

    public String getBoardViewPage(Model model, BoardRequestDto boardRequestDto, HttpServletRequest request) {
        Member member = jwtManager.getLoginMember(request);
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/board/view?id=" + boardRequestDto.getId();

        if (boardService.existBoard(boardRequestDto.getId())) {
            Board board = boardService.findById(boardRequestDto.getId());
            boolean includePrivate = isOwnerOrFollower(member, board.getMember());

            if (!visibilityAccessPolicy.canViewBoard(board, member, includePrivate)) {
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
            model.addAttribute("email", member.getEmail());
            model.addAttribute("profile", member.getProfile());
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
