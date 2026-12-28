package spring.study.studio.ops;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.web.server.ResponseStatusException;
import spring.study.H2JpaTest;
import spring.study.common.time.ServiceTime;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@H2JpaTest
@Import(AuditHistory.class)
class AuditHistoryTest {
    @Autowired EntityManager em;
    @Autowired AuditHistory history;

    @Test
    void filtersAuditRowsByWindowActorOutcomeAndRouteOnly() {
        LocalDateTime today = ServiceTime.now().minusMinutes(1);
        String flag = "PUT /api/studio/admin/flags/{name} name=club enabled=false";
        recordChange(2, flag, 204, today.minusDays(2));
        recordChange(2, flag, 403, today);
        recordChange(3, flag, 409, today);
        recordChange(2, "POST /admin/ip-blocks", 302, today);
        recordChange(2, flag, 500, today.minusDays(31));
        em.persist(new OpsEntry("flag", "club", 1));
        em.flush();
        em.clear();

        AuditHistory.Page failed = history.find(7, 2L, "failed", "FLAGS", null);
        assertThat(failed.items()).singleElement().satisfies(item -> {
            assertThat(item.label()).isEqualTo(flag);
            assertThat(item.actor()).isEqualTo(2L);
            assertThat(item.status()).isEqualTo(403);
        });
        assertThat(history.find(1, null, "success", "", null).items())
                .extracting(AuditHistory.Item::status).containsExactly(302L);
        assertThat(history.find(30, null, "all", "", null).items()).hasSize(4);
        assertThat(history.find(7, null, "all", "club", null).items()).isEmpty();
        assertThat(history.find(7, null, "all", "%", null).items()).isEmpty();
    }

    @Test
    void timestampTiesAndNewerInsertDoNotRepeatOrSkipRows() {
        LocalDateTime at = ServiceTime.now().minusHours(1).withNano(123456000);
        String label = "PATCH /api/admin/report/{id} id=";
        for (int i = 1; i <= 31; i++) recordChange(5, label + i, 200, at);
        AuditHistory.Page first = history.find(1, null, "all", "", null);
        assertThat(first.items()).hasSize(30);
        assertThat(first.items().get(29).label()).isEqualTo(label + 2);
        assertThat(first.nextCursor()).isNotNull();
        recordChange(5, label + 32, 200, at.plusMinutes(1));
        AuditHistory.Page last = history.find(1, null, "all", "", first.nextCursor());
        assertThat(last.items()).extracting(AuditHistory.Item::label).containsExactly(label + 1);
        assertThat(last.nextCursor()).isNull();
    }

    @Test
    void excludesUnexpectedMetadataAndRejectsInvalidRequests() {
        LocalDateTime at = ServiceTime.now().minusMinutes(1);
        recordChange(1, "POST /api/admin/files?token=private", 400, at);
        recordChange(1, "DELETE /admin/example/{id} id=7 email=test@example.invalid", 204, at);
        assertThat(history.find(1, null, "all", "", null).items()).extracting(AuditHistory.Item::label)
                .containsExactly("DELETE /admin/example/{id} id=7", "요청 경로 미기록");
        assertThat(history.find(1, null, "all", "private", null).items()).isEmpty();
        assertThatThrownBy(() -> history.find(90, null, "all", "", null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> history.find(1, null, "all", "", "broken|cursor"))
                .isInstanceOf(ResponseStatusException.class);
    }

    private void recordChange(long actor, String label, long status, LocalDateTime at) {
        OpsEntry entry = new OpsEntry("audit", label, status);
        entry.actor = actor;
        entry.loggedAt = at;
        em.persist(entry);
    }
}
