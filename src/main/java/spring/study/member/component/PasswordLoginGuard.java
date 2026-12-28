package spring.study.member.component;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.ClientIpResolver;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;

import java.util.UUID;

@Component
public class PasswordLoginGuard {
    private final MemberService members;
    private final BCryptPasswordEncoder encoder;
    private final IpBlockService blocks;
    private final PasswordAttemptLimiter limits;
    private final String missingMemberHash;

    public PasswordLoginGuard(MemberService members, BCryptPasswordEncoder encoder, IpBlockService blocks,
                              PasswordAttemptLimiter limits) {
        this.members = members;
        this.encoder = encoder;
        this.blocks = blocks;
        this.limits = limits;
        this.missingMemberHash = encoder.encode(UUID.randomUUID().toString());
    }

    public Member authenticate(String email, String password, String ipAddress) {
        String address = ClientIpResolver.canonicalAddress(ipAddress);
        if (address == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "로그인 요청의 IP를 확인할 수 없습니다.");
        }
        if (blocks.isBlocked(address)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "차단된 IP입니다.");
        }

        PasswordAttemptLimiter.Attempt attempt = limits.reserve(address, email);
        Member member;
        boolean matches;
        try {
            member = members.findMemberOrNull(email.strip());
            matches = encoder.matches(password, member == null ? missingMemberHash : member.getPassword());
            if (matches && member != null && member.isAccessBlocked()) throw new DisabledException("차단된 계정입니다.");
        } catch (RuntimeException failure) {
            limits.release(attempt);
            throw failure;
        }
        if (member == null || !matches) {
            int left = limits.failed(attempt);
            throw new BadCredentialsException("이메일이나 비밀번호를 확인해 주세요. 남은 시도 횟수는 " + left + "회입니다.");
        }
        limits.succeeded(attempt);
        return member;
    }
}
