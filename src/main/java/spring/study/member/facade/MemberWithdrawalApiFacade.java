package spring.study.member.facade;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import spring.study.account.service.AccountService;
import spring.study.aws.service.ImageS3Service;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.common.component.TransactionRunner;
import spring.study.common.web.ApiResponses;
import spring.study.jwt.component.LoginSessions;
import spring.study.member.entity.Member;
import spring.study.member.component.*;
import spring.study.member.service.MemberService;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class MemberWithdrawalApiFacade {
    private final PersonalDataCleanup personalDataCleanup;
    private final CommunityCleanup communityCleanup;
    private final ModerationCleanup moderationCleanup;
    private final LoginSessions sessions;
    private final MemberService memberService;
    private final ChatRoomMemberService roomMemberService;
    private final ChatMessageService messageService;
    private final AccountService accountService;
    private final ImageS3Service imageS3Service;
    private final TransactionRunner transactions;

    public ResponseEntity<?> withdraw(Member member, HttpServletRequest request, HttpServletResponse response) {
        ResponseEntity<?> result = transactions.write(() -> deleteMember(member));

        sessions.endWeb(request, response);

        return result;
    }

    private ResponseEntity<?> deleteMember(Member member) {
        removeMemberData(member);

        return ApiResponses.ok(Map.of("result", member.getId()));
    }

    @Transactional
    public ResponseEntity<?> deleteMember(String email) {
        return deleteMember(memberService.findMember(email));
    }

    private void removeMemberData(Member member) {
        // JWT authentication supplies a Redis-backed detached principal. Load
        // the managed aggregate only for this account-deletion operation,
        // which needs the member's lazy associations.
        Member managedMember = memberService.findById(member.getId());

        accountService.deleteByMember(managedMember);
        communityCleanup.removePostDependencies(managedMember);
        moderationCleanup.removeModerationHistory(managedMember);
        communityCleanup.removeCommunityActivity(managedMember);
        removeChatHistory(managedMember);
        personalDataCleanup.removePersonalContent(managedMember);

        imageS3Service.deleteImage(managedMember.getProfile());
        memberService.deleteById(managedMember.getId());
    }

    private void removeChatHistory(Member member) {
        roomMemberService.subCount(member);
        messageService.deleteByMember(member);
        roomMemberService.delete(member);
    }

}
