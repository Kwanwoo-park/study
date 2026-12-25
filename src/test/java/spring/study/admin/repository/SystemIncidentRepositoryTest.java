package spring.study.admin.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import spring.study.admin.dto.IncidentRequestContext;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.service.SystemIncidentService;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import(SystemIncidentService.class)
class SystemIncidentRepositoryTest {
    @Autowired SystemIncidentRepository repository;
    @Autowired SystemIncidentService service;
    @Autowired EntityManager entityManager;

    @Test
    void expiresOldAddressesWithoutDeletingIncidentHistory() {
        var cutoff = LocalDateTime.now().minusDays(30);
        for (int i = 0; i <= 1; i++) {
            repository.save(SystemIncident.builder().occurredAt(cutoff.minusDays(i).plusSeconds(1))
                    .requestMethod("GET").requestPath("/test").requestIp("192.0.2.7").openKey("key" + i)
                    .httpStatus(403).exceptionType("HTTP").errorMessage("Forbidden").build());
        }
        repository.flush();
        assertThat(repository.expireAddresses(cutoff)).isEqualTo(1);
        entityManager.clear();
        assertThat(service.recentPending()).extracting(SystemIncident::getRequestIp, SystemIncident::getOpenKey)
                .containsExactly(tuple("192.0.2.7", "key0"), tuple(null, null));
    }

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

        List<SystemIncident> recent = service.recentPending();
        assertThat(recent).hasSize(30).noneMatch(SystemIncident::isAcknowledged);
        assertThat(recent).extracting(SystemIncident::getOccurredAt)
                .isSortedAccordingTo(Comparator.reverseOrder()).doesNotContain(first, first.plusSeconds(1));
        assertThat(service.countUnacknowledged()).isEqualTo(32);

        Long newestId = recent.get(0).getId();
        var history = service.findHistory(0, null);
        assertThat(history.getTotalElements()).isEqualTo(33);
        assertThat(history.getContent()).hasSize(30).extracting(SystemIncident::getId)
                .startsWith(acknowledged.getId(), newestId);
        assertThat(service.findHistory(1, null).getContent()).extracting(SystemIncident::getOccurredAt)
                .containsExactly(first.plusSeconds(2), first.plusSeconds(1), first);
        assertThat(service.findHistory(99, null).getNumber()).isEqualTo(1);
        assertThat(service.findHistory(Integer.MAX_VALUE, null).getNumber()).isZero();

        service.acknowledge(newestId);
        repository.flush();
        entityManager.clear();
        assertThat(service.recentPending()).extracting(SystemIncident::getId).doesNotContain(newestId);
        assertThat(service.countUnacknowledged()).isEqualTo(31);

        assertThat(service.acknowledgeAll()).isEqualTo(31);
        assertThat(service.recentPending()).isEmpty();
        assertThat(service.countUnacknowledged()).isZero();
        assertThat(service.findHistory(0, null).getContent()).hasSize(30).allMatch(SystemIncident::isAcknowledged);
        assertThat(service.findHistory(1, null).getContent()).hasSize(3).allMatch(SystemIncident::isAcknowledged);
    }

    @Test
    void filtersStatusCodeRangesBeforePagingAndKeepsTheFilterWhenClampingThePage() {
        LocalDateTime first = LocalDateTime.of(2026, 11, 17, 9, 0);
        repository.save(incident(first, 400));
        for (int index = 1; index <= 30; index++) repository.save(incident(first.plusSeconds(index), 499));
        repository.save(incident(first.plusSeconds(31), 500));
        repository.save(incident(first.plusSeconds(32), 599));

        var clientErrors = service.findHistory(0, HttpStatus.Series.CLIENT_ERROR);
        assertThat(clientErrors.getTotalElements()).isEqualTo(31);
        assertThat(clientErrors.getContent()).hasSize(30).extracting(SystemIncident::getHttpStatus).containsOnly(499);
        var lastClientPage = service.findHistory(99, HttpStatus.Series.CLIENT_ERROR);
        assertThat(lastClientPage.getNumber()).isEqualTo(1);
        assertThat(lastClientPage.getContent()).extracting(SystemIncident::getHttpStatus).containsExactly(400);
        assertThat(service.findHistory(0, HttpStatus.Series.SERVER_ERROR).getContent())
                .extracting(SystemIncident::getHttpStatus).containsExactly(599, 500);
    }

    @Test
    void recordsHttpStatusAndGroupsOnlyMatchingOpenIncidents() {
        SystemIncidentService recorder = new SystemIncidentService(repository);
        var request = new IncidentRequestContext("GET", "/test-recorded-errors", null);
        var unavailable = new IllegalStateException("dependency unavailable");

        recorder.record(request, 500, unavailable);
        recorder.record(request, 503, unavailable);
        recorder.record(request, 503, unavailable);
        recorder.record(request, 400, new IllegalArgumentException("submitted fixture"));
        recorder.record(request, 499, null);
        entityManager.flush();
        entityManager.clear();

        assertThat(recorder.recentPending())
                .extracting(SystemIncident::getHttpStatus, SystemIncident::getOccurrenceCount, SystemIncident::getErrorMessage)
                .containsExactlyInAnyOrder(
                        tuple(500, 1L, "dependency unavailable"),
                        tuple(503, 2L, "dependency unavailable"),
                        tuple(400, 1L, "Bad Request"),
                        tuple(499, 1L, "HTTP 499"));
        Long acknowledgedId = recorder.recentPending().stream()
                .filter(incident -> incident.getHttpStatus() == 503).findFirst().orElseThrow().getId();
        recorder.acknowledge(acknowledgedId);
        entityManager.flush();
        recorder.record(request, 503, unavailable);
        assertThat(recorder.recentPending()).filteredOn(incident -> incident.getHttpStatus() == 503)
                .singleElement().satisfies(incident -> assertThat(incident.getOccurrenceCount()).isEqualTo(1));
    }

    private SystemIncident incident(LocalDateTime time) {
        return incident(time, 500);
    }

    private SystemIncident incident(LocalDateTime time, int httpStatus) {
        return SystemIncident.builder().occurredAt(time).requestMethod("GET").requestPath("/test")
                .httpStatus(httpStatus).exceptionType("TestException").errorMessage("test incident").build();
    }
}
