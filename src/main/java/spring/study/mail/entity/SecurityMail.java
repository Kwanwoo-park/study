package spring.study.mail.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;

@Getter
@Entity
@Table(name="security_mail", indexes=@Index(name="ix_security_mail_due", columnList="due_at,id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SecurityMail {
    public enum Kind {
        NEW_BROWSER("새 웹 브라우저에서 로그인했습니다."),
        NEW_APP("새 앱 기기에서 로그인했습니다."),
        PASSWORD("비밀번호를 변경하여 기존 로그인을 모두 종료했습니다."),
        ISSUED("관리자 복구 코드를 새로 발급하고 이전 코드를 폐기했습니다."),
        REVOKED("관리자 복구 코드를 모두 폐기했습니다."),
        USED("복구 코드로 로그인하여 기존 로그인을 모두 종료했습니다."),
        TOTP_ENABLED("관리자 인증 앱을 등록하고 기존 로그인을 모두 종료했습니다."),
        TOTP_DISABLED("관리자 인증 앱을 해제하고 이메일 인증으로 변경했습니다. 기존 로그인을 모두 종료했습니다."),
        SPIKE("비밀번호 로그인 실패가 급증했습니다. 관리자 메뉴에서 로그인 보안을 확인하세요.");

        public final String text;
        Kind(String text) { this.text = text; }
    }

    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="member_id", nullable=false)
    private Long memberId;
    @Enumerated(EnumType.STRING) @Column(nullable=false, length=24, columnDefinition="varchar(24)")
    private Kind kind;
    @Column(name="created_at", nullable=false)
    private Instant createdAt;
    @Column(name="due_at")
    private Instant dueAt;
    @Column(nullable=false)
    private int attempts;
    @Column(length=36)
    private String lease;

    public SecurityMail(Long memberId, Kind kind) {
        this.memberId = memberId;
        this.kind = kind;
        this.createdAt = this.dueAt = Instant.now();
    }
}
