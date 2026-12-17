package spring.study.notification.component;

import spring.study.common.trace.TraceFlow;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.common.service.EmitterService;
import spring.study.kafka.component.MessageProducer;
import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.entity.KafkaOutboxPayloadType;
import spring.study.kafka.repository.KafkaOutboxEventRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.entity.Group;
import spring.study.notification.repository.NotificationRepository;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({TraceFlow.class, NotificationService.class, NotificationReadStateCoordinator.class, MessageProducer.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NotificationReadStateCoordinatorTest {
    @Autowired TransactionTemplate transactions;
    @Autowired NotificationService notifications;
    @Autowired NotificationReadStateCoordinator coordinator;
    @Autowired NotificationRepository records;
    @Autowired KafkaOutboxEventRepository outbox;
    @Autowired MemberRepository members;
    @MockitoBean EmitterService emitters;
    @MockitoBean NotificationRealtimePublisher publisher;
    @MockitoBean IntegrationEventLogService eventLogs;
    @MockitoBean ObjectMapper json;

    @Test
    void readStateUpdatesAfterCommitAndRetriesRedis() {
        Member member = Member.builder().id(7L).build();
        LocalDateTime cutoff = LocalDateTime.now();
        var read = new NotificationReadState(member.getId(), null, null, null, cutoff);
        doThrow(new IllegalStateException("offline")).doNothing().when(publisher).publishReadState(read);

        transactions.executeWithoutResult(status -> {
            notifications.updateAllRead(member, cutoff);
            status.setRollbackOnly();
        });
        verifyNoInteractions(emitters, publisher);

        transactions.executeWithoutResult(status -> {
            notifications.updateAllRead(member, cutoff);
            verifyNoInteractions(emitters, publisher);
        });
        verify(emitters).applyReadState(read);
        verify(publisher).publishReadState(read);

        coordinator.retryPending();
        coordinator.retryPending();
        verify(publisher, times(2)).publishReadState(read);
        verify(emitters).applyReadState(read);
    }

    @Test
    void notificationAndOutboxCommitOrRollBackTogether() {
        Member member = members.save(Member.builder().email("queue@example.test").name("queue").role(Role.USER)
                .pwd("unused").phone("01000001234").birth("20000101").profile("profile.png").build());

        Long rolledBackId = transactions.execute(status -> {
            var notification = notifications.createNotification(member, "rollback", Group.ADMIN);
            assertQueued(member, notification.getId());
            status.setRollbackOnly();
            return notification.getId();
        });
        assertThat(records.findById(rolledBackId)).isEmpty();
        assertThat(outbox.findAll()).filteredOn(event -> member.getId().toString().equals(event.getEventKey())).isEmpty();

        var saved = notifications.createNotification(member, "commit", Group.ADMIN);
        assertThat(records.findById(saved.getId())).isPresent();
        assertQueued(member, saved.getId());
    }

    private void assertQueued(Member member, Long notificationId) {
        assertThat(outbox.findAll()).filteredOn(event -> member.getId().toString().equals(event.getEventKey()))
                .singleElement().extracting(KafkaOutboxEvent::resolvedPayloadType, KafkaOutboxEvent::getPayload)
                .containsExactly(KafkaOutboxPayloadType.NOTIFICATION, notificationId.toString());
    }
}
