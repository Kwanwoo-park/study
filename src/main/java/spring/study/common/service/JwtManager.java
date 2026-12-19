package spring.study.common.service;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import spring.study.common.exception.SessionRequiredException;
import spring.study.member.entity.Member;

/**
 * Provides the authenticated member from the JWT-populated SecurityContext.
 */
@Service
public class JwtManager {
    /** Use for APIs that return the standard session error when the viewer is absent. */
    public Member requireMember() {
        Member member = getLoginMember();
        if (member == null) throw new SessionRequiredException();
        return member;
    }

    /** Views and endpoints that handle anonymous access choose their own response. */
    public Member getLoginMember() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Member authenticatedMember)) return null;

        if (authenticatedMember.isAccessBlocked()) {
            logout();
            return null;
        }

        return authenticatedMember;
    }

    public void logout() {
        SecurityContextHolder.clearContext();
    }
}
