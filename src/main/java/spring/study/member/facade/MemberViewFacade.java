package spring.study.member.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import spring.study.account.service.AccountService;
import spring.study.board.service.BoardService;
import spring.study.common.service.JwtManager;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.service.VisibilityAccessPolicy.BoardScope;
import spring.study.common.web.MemberNavigation;
import spring.study.follow.service.FollowService;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class MemberViewFacade {
    private final MemberService memberService;
    private final BoardService boardService;
    private final FollowService followService;
    private final JwtManager jwtManager;
    private final AccountService accountService;
    private final VisibilityAccessPolicy visibilityPolicy;

    public String login(Model model, String error, String exception, String url) {
        Member member = jwtManager.getLoginMember();

        if (member != null) {
            if (member.getRole() == Role.USER)
                return "redirect:/board/main";
            else if (member.getRole() == Role.ADMIN)
                return "redirect:/admin/administrator";
        }

        model.addAttribute("error", error);
        model.addAttribute("exception", exception);
        model.addAttribute("url", url);

        return "member/login";
    }

    public String detail(String email, Model model) {
        Member member = jwtManager.getLoginMember();

        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/member/detail?email=" + email;

        String memberEmail = member.getEmail();

        if (!email.equals(memberEmail))
            return "redirect:/member/search/detail?email=" + email;

        addProfile(model, member, true);
        return "member/detail";
    }

    public String find() {
        return "member/find";
    }

    public String findByEmail() {
        return "member/email_find";
    }

    public String findByInfo() {
        return "member/info_find";
    }

    public String updatePassword(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/member/updatePassword";

        model.addAttribute("email", member.getEmail());
        model.addAttribute("emailVerificationRequired", true);

        return "member/updatePassword";
    }

    public String updatePhone(Model model) {
        Member member = jwtManager.getLoginMember();
        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/member/updatePhone";

        model.addAttribute("email", member.getEmail());
        model.addAttribute("phone", member.getPhone());
        model.addAttribute("birth", member.getBirth());

        return "member/updatePhone";
    }

    public String updatePassword(String email, Model model) throws Exception {
        model.addAttribute("email", email);
        model.addAttribute("emailVerificationRequired", false);

        return "member/updatePassword";
    }

    public String withdrawal(Model model) {
        Member member = jwtManager.getLoginMember();

        if (member == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/member/withdrawal";

        model.addAttribute("name", member.getName());

        return "member/withdrawal";
    }

    public String memberDetail(Model model, MemberRequestDto request, String source) {
        Member viewer = jwtManager.getLoginMember();
        if (viewer == null)
            return "redirect:/member/login?error=true&exception=Not Found&url=/member/search/detail?email=" + request.getEmail();

        Member target = profileTarget(viewer, request);
        if (viewer.getId().equals(target.getId())) {
            return "redirect:/member/detail?email=" + viewer.getEmail();
        }
        BoardScope scope = visibilityPolicy.boardScope(target, viewer, target.getVisibility());
        if (scope == BoardScope.DENIED) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "비공개 회원입니다.");
        }

        boolean following = scope == BoardScope.INCLUDING_PRIVATE;
        addProfile(model, target, following);
        model.addAttribute("status", following);
        MemberNavigation.addTo(model, viewer);
        model.addAttribute("chatEntry", "chat".equalsIgnoreCase(source));
        model.addAttribute("transferAccounts", accountService.findActiveByMember(target));

        return "member/member_detail";
    }

    private Member profileTarget(Member viewer, MemberRequestDto request) {
        if (request.getEmail() == null && request.getId() != null) {
            return memberService.findById(request.getId());
        }
        if (viewer.getEmail().equals(request.getEmail())) return viewer;
        return memberService.findMember(request.getEmail());
    }

    private void addProfile(Model model, Member target, boolean includePrivateBoards) {
        model.addAttribute("member", target);
        model.addAttribute("board_count", boardService.countByMember(target, includePrivateBoards));
        model.addAttribute("follower_count", followService.countFollowers(target));
        model.addAttribute("following_count", followService.countFollowing(target));
    }
}
