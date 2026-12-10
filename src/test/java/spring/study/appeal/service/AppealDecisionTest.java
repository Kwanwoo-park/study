package spring.study.appeal.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.admin.facade.AdminAppealFacade;
import spring.study.appeal.entity.Appeal;
import spring.study.appeal.dto.AppealResponseDto;
import spring.study.appeal.entity.AppealStatus;
import spring.study.appeal.repository.AppealRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.sanction.service.MemberSanctionService;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({AdminAppealFacade.class, AppealService.class, MemberSanctionService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AppealDecisionTest {
    @Autowired AdminAppealFacade decisions;
    @Autowired AppealService service;
    @Autowired AppealRepository appeals;
    @Autowired MemberRepository members;
    @MockitoBean NotificationService notifications;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectionPreservesAccountStateAndCanOnlyBeRecordedOnce(boolean blocked) {
        Appeal appeal = openAppeal(blocked);
        Long id = appeal.getId();

        decisions.rejectAppeal(id);

        assertThat(appeals.findById(id).orElseThrow().getStatus()).isEqualTo(AppealStatus.REJECTED);
        assertThat(members.findById(appeal.getMember().getId()).orElseThrow().isAccessBlocked()).isEqualTo(blocked);
        assertConflict(() -> decisions.rejectAppeal(id));
        assertConflict(() -> decisions.acceptAppeal(id));
        verify(notifications).createNotification(any(Member.class), eq("제출한 상소문이 반려되었습니다"), eq(Group.ADMIN));
        verifyNoMoreInteractions(notifications);
    }

    @Test
    void anUnblockedAccountCanStillHaveItsAppealRejectedAfterApprovalFails() {
        Appeal appeal = openAppeal(false);
        assertConflict(() -> decisions.acceptAppeal(appeal.getId()));
        assertThat(appeals.findById(appeal.getId()).orElseThrow().getStatus()).isEqualTo(AppealStatus.PENDING);
        decisions.rejectAppeal(appeal.getId());
        assertThat(appeals.findById(appeal.getId()).orElseThrow().getStatus()).isEqualTo(AppealStatus.REJECTED);
    }

    @Test
    void approvalUnblocksTheAccountAndPreventsSubsequentRejection() {
        Appeal appeal = openAppeal(true);
        decisions.acceptAppeal(appeal.getId());
        assertThat(appeals.findById(appeal.getId()).orElseThrow().getStatus()).isEqualTo(AppealStatus.ACCEPTED);
        assertThat(members.findById(appeal.getMember().getId()).orElseThrow().isAccessBlocked()).isFalse();
        assertConflict(() -> decisions.rejectAppeal(appeal.getId()));
    }

    @Test
    void historyIncludesOpenAndClosedAppealsInNewestFirstOrder() {
        Appeal old = openAppeal(false);
        decisions.rejectAppeal(old.getId());
        Appeal recent = openAppeal(true);
        decisions.acceptAppeal(recent.getId());
        Appeal pending = openAppeal(true);

        assertThat(service.findAll(null, 0, 2).getContent())
                .extracting(AppealResponseDto::getId)
                .containsExactly(pending.getId(), recent.getId());
        assertThat(service.findAll(null, 1, 2).getContent().get(0).getId()).isEqualTo(old.getId());
        assertThat(service.findByMember(old.getMember()))
                .extracting(AppealResponseDto::getId).containsExactly(old.getId());
    }

    private Appeal openAppeal(boolean blocked) {
        String key = UUID.randomUUID().toString();
        Member author = Member.builder().email(key + "@example.test").name("회원").pwd("test")
                .phone(key).birth("2000-01-01").profile(Member.DEFAULT_PROFILE).role(Role.USER).build();
        if (blocked) author.ban();
        return appeals.save(Appeal.builder().member(members.save(author)).title("재검토 요청").content("상소 내용").build());
    }

    private void assertConflict(Runnable decision) {
        assertThatThrownBy(decision::run).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }
}
