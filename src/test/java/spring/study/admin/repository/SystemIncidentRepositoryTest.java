package spring.study.admin.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.service.SystemIncidentService;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import(SystemIncidentService.class)
class SystemIncidentRepositoryTest {
    @Autowired SystemIncidentRepository repository;
    @Autowired SystemIncidentService service;
    @Autowired EntityManager entityManager;

    @Test
    void listsThirtyNewestPendingIncidentsAndAcknowledgesAllWithoutDeletingHistory() {
        LocalDateTime first = LocalDateTime.of(2026, 11, 17, 9, 0);
        for (int index = 0; index < 32; index++) {
            repository.save(incident(first.plusSeconds(index)));
        }
        SystemIncident acknowledged = incident(first.plusSeconds(31));
        acknowledged.acknowledge(first.plusMinutes(2));
        repository.save(acknowledged);
        repository.flush();
        entityManager.clear();

        List<SystemIncident> recent = service.findRecentUnacknowledged();
        assertThat(recent).hasSize(30).noneMatch(SystemIncident::isAcknowledged);
        assertThat(recent).extracting(SystemIncident::getOccurredAt)
                .isSortedAccordingTo(Comparator.reverseOrder()).doesNotContain(first, first.plusSeconds(1));
        assertThat(service.countUnacknowledged()).isEqualTo(32);

        Long newestId = recent.get(0).getId();
        var history = service.findHistory(0);
        assertThat(history.getTotalElements()).isEqualTo(33);
        assertThat(history.getContent()).hasSize(30).extracting(SystemIncident::getId)
                .startsWith(acknowledged.getId(), newestId);
        assertThat(service.findHistory(1).getContent()).extracting(SystemIncident::getOccurredAt)
                .containsExactly(first.plusSeconds(2), first.plusSeconds(1), first);
        assertThat(service.findHistory(99).getNumber()).isEqualTo(1);
        assertThat(service.findHistory(Integer.MAX_VALUE).getNumber()).isZero();

        service.acknowledge(newestId);
        repository.flush();
        entityManager.clear();
        assertThat(service.findRecentUnacknowledged()).extracting(SystemIncident::getId).doesNotContain(newestId);
        assertThat(service.countUnacknowledged()).isEqualTo(31);

        assertThat(service.acknowledgeAll()).isEqualTo(31);
        assertThat(service.findRecentUnacknowledged()).isEmpty();
        assertThat(service.countUnacknowledged()).isZero();
        assertThat(service.findHistory(0).getContent()).hasSize(30).allMatch(SystemIncident::isAcknowledged);
        assertThat(service.findHistory(1).getContent()).hasSize(3).allMatch(SystemIncident::isAcknowledged);
    }

    private SystemIncident incident(LocalDateTime time) {
        return SystemIncident.builder().occurredAt(time).requestMethod("GET").requestPath("/test")
                .httpStatus(500).exceptionType("TestException").errorMessage("test incident").build();
    }
}
