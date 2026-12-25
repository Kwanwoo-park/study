package spring.study.admin.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import spring.study.common.component.RequestRateLimiter;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.mail.service.EmailVerificationService;
import spring.study.member.dto.PasswordChangedEvent;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.member.service.MemberService;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.verify;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import spring.study.jwt.service.JwtCookieService;
import spring.study.mail.component.SecurityNoticeListener;
import spring.study.mail.service.SecurityMailQueue;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "naver.id=unit", "security.jwt.secure-cookie=true"}, showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({AdminRecoveryCodes.class, MemberService.class, RefreshTokenService.class,
        SecurityNoticeListener.class, SecurityMailQueue.class, JwtCookieService.class})
class AdminRecoveryCodesTest {
    @MockitoBean StringRedisTemplate redis;
    @MockitoBean JavaMailSender sender;
    @Autowired AdminRecoveryCodes codes;
    @Autowired MemberRepository members;
    @Autowired MemberService memberService;
    @Autowired RefreshTokenService sessions;
    @Autowired JdbcTemplate database;
    @Autowired ApplicationEventPublisher events;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean RequestRateLimiter limits;
    @MockitoBean EmailVerificationService mail;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void securityMailAndAccountChangesRollBackTogether() {
        var tx = new TransactionTemplate(transactions);
        Long id = tx.execute(status -> {
            var owner = login("rollback", Role.ADMIN);
            codes.issue(owner.getId(), "rollback");
            assertThat(countJobs(owner.getId())).isEqualTo(2);
            status.setRollbackOnly();
            return owner.getId();
        });
        assertThat(countJobs(id)).isZero();
    }

    private int countJobs(Long id) {
        return database.queryForObject("select count(*) from security_mail where member_id = ?", Integer.class, id);
    }

    @Test
    void pagesShowOnlyAvailableFormsAndNeverRenderIssuedCodesOnReload() {
        var templates = new ClassLoaderTemplateResolver();
        templates.setPrefix("templates/");
        templates.setSuffix(".html");
        templates.setCharacterEncoding("UTF-8");
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(templates);
        var context = new Context();
        var owner = login("page", Role.ADMIN);
        var batch = codes.issue(owner.getId(), "page");
        context.setVariable("status", codes.status(owner.getId()));
        context.setVariable("isMobile", false);
        var totals = java.util.Map.of("failure", 39L);
        var top = new LoginMonitor.Activity("example", 39, 0, 3);
        context.setVariable("stats", new LoginMonitor.Snapshot(totals, java.util.List.of(top),
                java.util.List.of(), java.util.List.of(), 30));
        context.setVariable("totals", totals);
        context.setVariable("failedMail", 1L);
        assertThat(engine.process("admin/login-security", context))
                .contains("비밀번호 불일치", "example", "39", "보안 메일 1건", "접속 IP별 실패");
        assertThat(engine.process("admin/recovery-codes", context))
                .contains("10개", "모두 폐기").doesNotContain(batch.codes().get(0));
        context.setVariable("emailSent", false);
        context.setVariable("recoveryAvailable", true);
        assertThat(engine.process("member/admin-code", context)).contains("id=\"backup-code\"")
                .doesNotContain("id=\"digits\"", "id=\"switch-method\"", "disabled", "hidden");
        context.setVariable("emailSent", true);
        assertThat(engine.process("member/admin-code", context)).contains("id=\"digits\"", "id=\"switch-method\"", "disabled");
    }

    @Test
    void storesOnlyHashesAndConsumesOnceForTheCorrectAdminWhileRevokingOnlyTheirSessions() {
        var owner = login("owner", Role.ADMIN);
        var other = login("other", Role.ADMIN);
        Long id = owner.getId();
        assertThat(codes.status(id).getRemaining()).isZero();
        var batch = codes.issue(id, "owner");
        assertThat(batch.codes()).hasSize(10).doesNotHaveDuplicates()
                .allMatch(code -> code.matches("[0-9A-F]{8}(-[0-9A-F]{8}){3}"));
        members.flush(); // The JDBC inspection runs inside the still-open JPA test transaction.
        assertThat(database.queryForList("select code_hash from admin_recovery_code", String.class))
                .hasSize(10).allMatch(hash -> hash.matches("[0-9a-f]{64}"));
        assertThat(codes.status(id).getRemaining()).isEqualTo(10);
        assertThat(codes.status(id).getIssuedAt()).isNotNull();
        String code = batch.codes().get(0);
        assertThat(codes.recover(other, code)).isFalse();
        assertThat(codes.recover(owner, "not valid")).isFalse();
        assertThat(sessions.isSessionValid("owner", id)).isTrue();
        assertThat(codes.recover(owner, code.toLowerCase(Locale.ROOT).replace("-", ""))).isTrue();
        assertThat(codes.recover(owner, code)).isFalse();
        assertThat(codes.status(id).getRemaining()).isEqualTo(9);
        assertThat(codes.status(id).getLastUsedAt()).isNotNull();
        verify(mail).clearPasswordProofs(id, owner.getEmail());
        assertThat(sessions.isSessionValid("owner", id)).isFalse();
        assertThat(sessions.isSessionValid("other", other.getId())).isTrue();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedLoginRollsBackAndOnlyOneConcurrentRecoveryCanCommit() throws Exception {
        var owner = login("concurrent", Role.ADMIN);
        Long id = owner.getId();
        var tx = new TransactionTemplate(transactions);
        var workers = Executors.newFixedThreadPool(2);
        try {
            String code = codes.issue(id, "concurrent").codes().get(0);
            tx.executeWithoutResult(status -> {
                assertThat(codes.recover(members.findByIdForUpdate(id).orElseThrow(), code)).isTrue();
                status.setRollbackOnly();
            });
            assertThat(sessions.isSessionValid("concurrent", id)).isTrue();
            assertThat(codes.status(id).getRemaining()).isEqualTo(10);
            var start = new CountDownLatch(1);
            Callable<Boolean> attempt = () -> {
                start.await();
                return tx.execute(status -> codes.recover(members.findByIdForUpdate(id).orElseThrow(), code));
            };
            var first = workers.submit(attempt);
            var second = workers.submit(attempt);
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isNotEqualTo(second.get(10, TimeUnit.SECONDS));
            assertThat(codes.status(id).getRemaining()).isEqualTo(9);
            assertThat(sessions.isSessionValid("concurrent", id)).isFalse();
        } finally {
            workers.shutdownNow();
            sessions.revoke(id);
            members.deleteById(id);
        }
    }

    @Test
    void replacementRevocationPasswordChangeAndLossOfRoleInvalidateOutstandingCodes() {
        var owner = login("owner", Role.ADMIN);
        Long id = owner.getId();
        String first = codes.issue(id, "owner").codes().get(0);
        String second = codes.issue(id, "owner").codes().get(0);
        assertThat(codes.recover(owner, first)).isFalse();
        assertThat(codes.status(id).getRemaining()).isEqualTo(10);
        codes.revoke(id, "owner");
        assertThat(codes.recover(owner, second)).isFalse();
        assertThat(codes.available(id)).isFalse();
        codes.issue(id, "owner");
        events.publishEvent(new PasswordChangedEvent(id, owner.getEmail()));
        assertThat(codes.available(id)).isFalse();
        codes.issue(id, "owner");
        memberService.updateRole(id, Role.USER);
        assertThat(codes.available(id)).isFalse();
    }

    @Test
    void refusesOrdinaryMembersAndOtherSessions() {
        var user = login("user", Role.USER);
        var admin = login("admin", Role.ADMIN);
        assertThatThrownBy(() -> codes.issue(user.getId(), "user")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> codes.issue(admin.getId(), "user")).isInstanceOf(ResponseStatusException.class);
    }

    private Member login(String name, Role role) {
        var member = members.saveAndFlush(Member.builder().name(name).email(name + "@example.test").pwd("hash")
                .role(role).phone(name).birth("20000101").profile("profile.png").build());
        sessions.saveSession("jti-" + name, member, Duration.ofMinutes(5), "127.0.0.1", name, "WEB");
        return member;
    }
}
