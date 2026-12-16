package spring.study.report.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.repository.NotificationRepository;
import spring.study.notification.service.NotificationService;
import spring.study.report.dto.BugReportRequest;
import spring.study.report.entity.BugProgress;
import spring.study.report.facade.BugReportFacade;
import spring.study.report.repository.ReportRepository;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({BugReportService.class, BugReportFacade.class, MemberService.class, NotificationService.class})
class BugReportPersistenceTest {
    @Autowired BugReportFacade reports;
    @Autowired MemberRepository members;
    @Autowired ReportRepository contentReports;
    @Autowired NotificationRepository notifications;

    @Test
    void bugReportsAreSeparateAndOnlyAdminsGetAnAlertWithoutDetails() {
        var reporter = member("신고자", Role.USER);
        member("다른 회원", Role.USER);
        var admin = member("관리자", Role.ADMIN);
        var second = member("운영자", Role.ADMIN);
        reports.submit(reporter, new BugReportRequest("  제목  ", "  채팅방 ", "  첫 줄\n두 번째 줄  "));

        var item = reports.list(0).getContent().get(0);
        assertThat(item.reporterId()).isEqualTo(reporter.getId());
        assertThat(item.reporterName()).isEqualTo("신고자");
        assertThat(item.title()).isEqualTo("제목");
        assertThat(item.screen()).isEqualTo("채팅방");
        assertThat(item.description()).isEqualTo("첫 줄\n두 번째 줄");
        assertThat(item.submittedAt()).isNotNull();
        assertThat(contentReports.count()).isZero();
        var alerts = notifications.findAll();
        assertThat(alerts).extracting(n -> n.getMember().getId()).containsExactlyInAnyOrder(admin.getId(), second.getId());
        assertThat(alerts).allSatisfy(alert -> {
            assertThat(alert.getNotiGroup()).isEqualTo(Group.ADMIN);
            assertThat(alert.getUrl()).isEqualTo("/admin/report/bugs");
            assertThat(alert.getMessage()).contains("#" + item.id()).doesNotContain("제목", "채팅방", "첫 줄", "신고자");
        });
    }

    @Test
    void reportKeepsAnOrderedHistoryOfBuildAndIncidentReferences(@Autowired jakarta.persistence.EntityManager em) {
        var author = member("회원", Role.USER);
        var admin = member("담당자", Role.ADMIN);
        reports.submit(author, new BugReportRequest("제목", "화면", "설명"));
        var id = reports.list(0).getContent().get(0).id();
        reports.update(id, new BugProgress(BugProgress.State.INVESTIGATING, admin.getId(), "", 9L, "확인 중"));
        reports.update(id, new BugProgress(BugProgress.State.FIXED, admin.getId(), "build-42", 9L, "수정"));
        em.flush();
        em.clear();
        var steps = reports.history(java.util.List.of(id)).get(id);
        assertThat(steps).extracting(BugProgress::getState)
                .containsExactly(BugProgress.State.INVESTIGATING, BugProgress.State.FIXED);
        assertThat(steps.get(1).getBuildId()).isEqualTo("build-42");
        assertThat(steps.get(1).getIncidentId()).isEqualTo(9L);
    }

    @Test
    void newestFirstWithTwentyPerPageAndRemovalOnWithdrawal() {
        var reporter = member("회원", Role.USER);
        for (int i = 1; i <= 21; i++) {
            reports.submit(reporter, new BugReportRequest("버그 " + i, "  ", "내용"));
        }
        var recent = reports.list(-1);
        assertThat(recent.getTotalElements()).isEqualTo(21);
        assertThat(recent.getContent()).hasSize(20);
        assertThat(recent.getContent().get(0).title()).isEqualTo("버그 21");
        assertThat(recent.getContent().get(0).screen()).isNull();
        assertThat(reports.list(1).getContent()).singleElement().satisfies(item -> assertThat(item.title()).isEqualTo("버그 1"));
        members.delete(reporter);
        members.flush();
        assertThat(reports.list(0)).isEmpty();
    }

    private Member member(String name, Role role) {
        return members.save(Member.builder().email(name.replace(" ", "") + "@example.test").name(name).pwd("test")
                .phone(name).birth("2000-01-01").profile(Member.DEFAULT_PROFILE).role(role).build());
    }
}
