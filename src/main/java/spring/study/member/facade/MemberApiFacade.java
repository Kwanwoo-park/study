package spring.study.member.facade;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import spring.study.common.web.ApiResponses;
import spring.study.jwt.component.AdminLogin;
import spring.study.jwt.component.JwtAuthenticationFilter;
import org.springframework.data.domain.Slice;
import org.springframework.web.server.ResponseStatusException;
import spring.study.member.entity.Role;
import spring.study.common.component.BusinessResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import spring.study.aws.service.ImageS3Service;
import spring.study.common.component.ImageFiles;
import spring.study.common.component.RateLimit;
import spring.study.common.component.RequestRateLimiter;
import spring.study.common.component.TransactionRunner;
import spring.study.common.entity.CommonVisibility;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.jwt.component.LoginSessions;
import spring.study.mail.entity.EmailVerificationPurpose;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.component.PasswordLoginGuard;
import spring.study.member.component.PasswordPolicy;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.dto.MemberResponseDto;
import spring.study.member.dto.MemberSearchPage;
import spring.study.member.dto.MemberSearchResponseDto;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.member.service.UserService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class MemberApiFacade {
    private final AdminLogin adminLogin;
    private final LoginSessions sessions;
    private final RequestRateLimiter limits;
    private final MemberService memberService;
    private final UserService userService;
    private final ForbiddenService forbiddenService;
    private final NotificationService notificationService;
    private final ImageS3Service imageS3Service;
    private final PasswordLoginGuard passwordLoginGuard;
    private final TransactionRunner transactions;
    private final EmailVerificationService emailVerification;
    private final spring.study.member.component.CompromisedPasswords compromisedPasswords;

    public ResponseEntity<?> login(MemberRequestDto dto, HttpServletRequest request, HttpServletResponse response, String ipAddress) {
        if (!StringUtils.hasText(dto.getEmail())) return invalidInput("이메일이 입력되지 않았습니다");
        if (!StringUtils.hasText(dto.getPassword())) return invalidInput("비밀번호가 입력되지 않았습니다");

        Member member;
        try {
            member = passwordLoginGuard.authenticate(dto.getEmail(), dto.getPassword(), ipAddress);
        } catch (BadCredentialsException failure) {
            return failure(HttpStatus.BAD_REQUEST, -1L, failure.getMessage());
        } catch (DisabledException failure) {
            return failure(HttpStatus.BAD_REQUEST, -2L, failure.getMessage());
        }

        if (member.getRole() == Role.ADMIN) return adminLogin.web(member, response);
        member = memberService.updateLastLoginTime(member.getId());
        sessions.startWeb(member, request, response, ipAddress);
        return memberResponse(member);
    }

    public ResponseEntity<?> register(MemberRequestDto dto, String registrationAttempt) {
        if (!StringUtils.hasText(dto.getEmail())) return invalidInput("이메일이 입력되지 않았습니다");
        String problem = PasswordPolicy.problem(dto.getPassword(), dto.getEmail());
        if (problem != null) return invalidInput(problem);
        if (!StringUtils.hasText(dto.getName())) return invalidInput("이름이 입력되지 않았습니다");
        ResponseEntity<?> contactError = validateContact(dto);
        if (contactError != null) return contactError;

        if (forbiddenService.findWordList(Status.APPROVAL, dto.getName()) != 0) {
            return failure(HttpStatus.UNPROCESSABLE_CONTENT, -1L, "금칙어를 사용하였습니다");
        }

        String email = dto.getEmail().trim();
        if (!emailVerification.consumeRegistration(registrationAttempt, email)) {
            return failure(HttpStatus.FORBIDDEN, -403L, "가입용 이메일 인증을 완료한 후 5분 이내에 가입해 주세요");
        }

        compromisedPasswords.check(dto.getPassword());
        dto.setEmail(email);
        return transactions.write(() -> createRegisteredMember(dto));
    }

    private ResponseEntity<?> createRegisteredMember(MemberRequestDto dto) {
        MemberResponseDto response = userService.createUser(dto);
        if (response == null) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, -2L, "회원가입에 실패하였습니다");
        }

        notificationService.createNotification(memberService.findAdministrator(), dto.getName() + "님이 회원가입 하였습니다", Group.ADMIN);
        return ApiResponses.ok(Map.of("result", response.getId()));
    }

    public ResponseEntity<?> duplicateCheck(String email) {
        if (email.isBlank()) return invalidInput("이메일이 없습니다");
        if (memberService.existEmail(email)) {
            return BusinessResponse.DUPLICATE_EMAIL.expected(failure(HttpStatus.CONFLICT, -10L, "이미 존재하는 이메일입니다"));
        }
        return ApiResponses.ok();
    }

    public ResponseEntity<?> changeProfileImage(MultipartFile file, Member member) {
        if (!ImageFiles.supported(file)) {
            return invalidInput("지원하지 않는 파일 포맷입니다");
        }

        String imageUrl = "", oldProfile;

        try {
            imageUrl = imageS3Service.uploadImageToS3(file);
            oldProfile = member.getProfile();

            member.setProfile(imageUrl);
            memberService.updateProfile(member.getId(), imageUrl);
        } catch (Exception e) {
            imageS3Service.deleteImage(imageUrl);
            log.error("profile image change failed", e);
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, -10L, "이미지 업로드 중 오류가 발생하였습니다");
        }

        imageS3Service.deleteImage(oldProfile);

        return ApiResponses.ok(Map.of("result", member.getId()));
    }

    public ResponseEntity<?> findEmail(String email) {
        if (email.isBlank()) return invalidInput("이메일이 없습니다");
        return memberResponse(memberService.findMember(email));
    }

    public ResponseEntity<?> findInfo(String birth, String phone) {
        if (!StringUtils.hasText(birth)) return invalidInput("생년월일이 입력되지 않았습니다");
        if (!StringUtils.hasText(phone)) return invalidInput("전화번호가 입력되지 않았습니다");

        Member member = memberService.findMember(userService.replacePhoneNumber(phone), birth);

        if (member == null) {
            return failure(HttpStatus.NOT_FOUND, -10L, "존재하지 않는 회원 정보입니다");
        }
        return ApiResponses.ok(Map.of("member", Map.of("email", member.getEmail())));
    }

    public ResponseEntity<?> updatePassword(String password, Member member) {
        if (!StringUtils.hasText(password)) return invalidInput("비밀번호가 입력되지 않았습니다");
        compromisedPasswords.check(password);

        return ApiResponses.ok(Map.of("result", userService.updatePwd(member.getId(), password)));
    }

    public ResponseEntity<?> updateVisibility(CommonVisibility visibility, Member member) {
        if (visibility == null) {
            return failure(HttpStatus.BAD_REQUEST, -1L, "공개 설정을 선택해 주세요.");
        }

        long memberId = memberService.updateVisibility(member.getId(), visibility);

        return ApiResponses.ok(Map.of(
                "result", memberId,
                "visibility", visibility
        ));
    }

    public ResponseEntity<?> updatePhone(MemberRequestDto dto, Member member) {
        if (!StringUtils.hasText(dto.getEmail())) return invalidInput("이메일이 입력되지 않았습니다");
        if (!member.getEmail().equals(dto.getEmail())) {
            return failure(HttpStatus.FORBIDDEN, -1L, "본인의 회원 정보만 변경할 수 있습니다.");
        }
        ResponseEntity<?> contactError = validateContact(dto);
        if (contactError != null) return contactError;

        int result = memberService.updatePhoneAndBirth(member.getId(), dto.getPhone(), dto.getBirth());

        if (result == -2) {
            return BusinessResponse.DUPLICATE_PHONE.expected(failure(HttpStatus.CONFLICT, -2L, "이미 존재하는 전화번호입니다"));
        }
        return ApiResponses.ok(Map.of("result", member.getId()));
    }

    public ResponseEntity<MemberSearchPage> search(String name, Member viewer, Long beforeId) {
        Slice<MemberSearchResponseDto> page = memberService.findMembersByName(viewer, name, beforeId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MemberSearchPage.from(page));
    }

    private ResponseEntity<?> validateContact(MemberRequestDto dto) {
        if (!StringUtils.hasText(dto.getPhone())) return invalidInput("전화번호가 입력되지 않았습니다");
        if (!StringUtils.hasText(dto.getBirth())) return invalidInput("생년월일이 입력되지 않았습니다");

        if (dto.getBirth().equals("1900-01-01")) {
            return failure(HttpStatus.BAD_REQUEST, -2L, "유효하지 않은 생년월일 입니다");
        }
        return null;
    }

    private ResponseEntity<?> invalidInput(String message) {
        return failure(HttpStatus.BAD_REQUEST, -10L, message);
    }

    private ResponseEntity<?> failure(HttpStatus status, long result, String message) {
        return ApiResponses.status(status, Map.of("result", result, "message", message));
    }

    private ResponseEntity<?> memberResponse(Member member) {
        return ApiResponses.ok(Map.of("result", member.getId(), "member", member));
    }

    public ResponseEntity<?> logout(Member member, HttpServletRequest request, HttpServletResponse response) {
        sessions.endWeb(request, response);

        return ApiResponses.ok(Map.of(
                "result", member == null ? 0L : member.getId()
        ));
    }

    public ResponseEntity<?> recoverPassword(MemberRequestDto requestDto, Member loginMember) {
        if (loginMember != null) {
            return invalidInput("회원 설정의 비밀번호 변경 절차를 이용해주세요");
        }

        String password = requestDto.getPassword();
        String email = requestDto.getEmail();
        String problem = PasswordPolicy.problem(password, email);
        if (problem != null) return invalidInput(problem);
        String failureMessage = "5분 이내에 가입한 이메일의 인증을 완료한 후 다시 시도해 주세요";
        if (!emailVerification.consume(EmailVerificationPurpose.EMAIL, email, email, requestDto.getVerificationToken()))
            return failure(HttpStatus.FORBIDDEN, -403L, failureMessage);

        Member member = memberService.findMemberOrNull(email);
        if (member == null) return failure(HttpStatus.FORBIDDEN, -403L, failureMessage);
        return updatePassword(password, member);
    }

    private String passwordSession(HttpServletRequest request) {
        Object id = request.getAttribute(JwtAuthenticationFilter.SESSION_ID);
        if (id instanceof String session && !session.isBlank()) return session;
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요.");
    }

    public ResponseEntity<?> sendPasswordCode(Member member, HttpServletRequest request) {
        limits.check(RateLimit.SEND_CODE, RateLimit.email(member.getEmail()));
        emailVerification.send(EmailVerificationPurpose.PASSWORD_CHANGE, member.getId().toString(), member.getEmail(), passwordSession(request));

        return ApiResponses.ok(Map.of(
                "result", member.getId(),
                "resendAfterSeconds", EmailVerificationService.RESEND_COOLDOWN.toSeconds(),
                "message", "인증번호를 이메일로 발송했습니다"
        ));
    }

    public ResponseEntity<?> verifyPasswordChange(String code, Member member, HttpServletRequest request) {
        limits.check(RateLimit.VERIFY_CODE, RateLimit.email(member.getEmail()));
        emailVerification.verifyPasswordChange(member.getId().toString(), member.getEmail(), code, passwordSession(request));

        return ApiResponses.ok(Map.of(
                "result", member.getId(),
                "message", "이메일 인증이 완료되었습니다"
        ));
    }

    public ResponseEntity<?> changeOwnPassword(String password, Member member, HttpServletRequest request, HttpServletResponse response) {
        String problem = PasswordPolicy.problem(password, member.getEmail());
        if (problem != null) return invalidInput(problem);
        if (!emailVerification.consumePasswordChange(member.getId().toString(), member.getEmail(), passwordSession(request))) {
            return failure(HttpStatus.FORBIDDEN, -10L, "이메일 인증 후 비밀번호를 변경할 수 있습니다");
        }

        ResponseEntity<?> result = updatePassword(password, member);

        sessions.endWeb(request, response);

        return result;
    }
}
