package spring.study.kafka.component;

import spring.study.common.trace.TraceFlow;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.entity.KafkaOutboxPayloadType;
import spring.study.kafka.repository.KafkaOutboxEventRepository;
import spring.study.kafka.service.KafkaOutboxEventService;
import spring.study.notification.service.NotificationService;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import(KafkaOutboxEventService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OutboxDeliveryTest {
    @Autowired KafkaOutboxEventRepository rows;
    @Autowired KafkaOutboxEventService outbox;

    @BeforeEach
    void clear() {
        rows.deleteAll();
    }

    @Test
    void invalidPayloadBlocksOnlyItsRoomAndKafkaRunsOutsideTheTransaction() {
        var broken = save("room1", "{");
        var later = save("room1", "{}");
        var other = save("room2", "{}");
        KafkaTemplate<String, Object> kafka = mock();
        when(kafka.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, Object>>any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            ProducerRecord<String, Object> record = invocation.getArgument(0);
            assertThat(record.key()).isEqualTo("room2");
            return CompletableFuture.completedFuture(null);
        });
        var dispatcher = new KafkaOutboxDispatcher(outbox, mock(NotificationService.class), kafka, new ObjectMapper(), mock(IntegrationEventLogService.class), new TraceFlow());
        var result = dispatcher.publishPendingEvents();
        assertThat(result.processedCount()).isOne();
        assertThat(result.failed()).isFalse();
        assertThat(rows.existsById(other.getId())).isFalse();
        assertThat(rows.findById(broken.getId()).orElseThrow().getAttemptCount()).isOne();
        assertThat(rows.existsById(later.getId())).isTrue();
        assertThat(outbox.readyIds(LocalDateTime.now(), PageRequest.of(0, 20))).isEmpty();
    }

    @Test
    void aStaleWorkerCannotCompleteAReclaimedEvent() {
        var row = save("room1", "{}");
        var old = outbox.claim(row.getId());
        assertThat(outbox.claim(row.getId())).isNull();
        var expired = rows.findById(row.getId()).orElseThrow();
        org.springframework.test.util.ReflectionTestUtils.setField(expired, "nextAttemptAt", LocalDateTime.now().minusMinutes(1));
        rows.saveAndFlush(expired);
        var current = outbox.claim(row.getId());
        assertThat(outbox.complete(old)).isFalse();
        assertThat(outbox.fail(old, "stale", LocalDateTime.now())).isNull();
        assertThat(rows.findById(row.getId()).orElseThrow().getDispatchToken()).isEqualTo(current.token());
        assertThat(outbox.complete(current)).isTrue();
        assertThat(rows.existsById(row.getId())).isFalse();
    }

    private KafkaOutboxEvent save(String key, String body) {
        return rows.saveAndFlush(new KafkaOutboxEvent("topic", key, KafkaOutboxPayloadType.CHAT_MESSAGE, body, null));
    }
}
