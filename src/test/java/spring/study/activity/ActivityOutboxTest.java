package spring.study.activity;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.data.repository.config.BootstrapMode;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import spring.study.H2JpaTest;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.board.entity.Board;
import spring.study.common.config.JacksonConfig;
import spring.study.common.trace.TraceFlow;
import spring.study.kafka.component.MessageProducer;
import spring.study.kafka.config.KafkaTopics;
import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.entity.KafkaOutboxPayloadType;
import spring.study.kafka.repository.KafkaOutboxEventRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.notification.dto.NotificationDispatch;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.repository.NotificationRepository;
import spring.study.notification.service.NotificationService;
import spring.study.studio.social.Mention;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@H2JpaTest(bootstrapMode = BootstrapMode.LAZY)
@Import({TraceFlow.class, JacksonConfig.class, MessageProducer.class, NotificationService.class})
class ActivityOutboxTest {
    @Autowired EntityManager entityManager;
    @Autowired KafkaOutboxEventRepository outbox;
    @Autowired ApplicationEventPublisher events;
    @Autowired NotificationService notifications;
    @Autowired NotificationRepository records;
    @Autowired MemberRepository members;
    @Autowired TransactionTemplate transactions;
    @MockitoBean IntegrationEventLogService logs;

    @Test
    void businessEventsAreContentFreeAndRolledBackTogether() {
        Member actor = Member.builder().id(9L).email("sensitive@example.test").build();
        Board post = Board.builder().id(8L).content("sensitive post").member(actor).build();
        events.publishEvent(Mention.post(post));
        events.publishEvent(new NotificationDispatch(123,9));
        events.publishEvent(Activity.personal(Activity.Kind.DIARY,9));
        outbox.flush();
        List<KafkaOutboxEvent> entries = outbox.findAll();
        assertThat(entries).extracting(KafkaOutboxEvent::getTopic).containsExactlyInAnyOrder(
                KafkaTopics.NOTIFICATION, KafkaTopics.ACTIVITY,KafkaTopics.ACTIVITY,KafkaTopics.ACTIVITY);
        assertThat(entries).extracting(KafkaOutboxEvent::getPayload).allSatisfy(value ->
                assertThat(value).doesNotContain("sensitive","example.test"));
        TestTransaction.flagForRollback();
        TestTransaction.end();
        assertThat(outbox.count()).isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void notificationAndOutboxCommitOrRollBackTogether() {
        Member member = members.save(Member.builder().email("queue@example.test").name("queue").role(Role.USER)
                .pwd("unused").phone("01000001234").birth("20000101").profile("profile.png").build());
        try {
            Long rolledBackId = transactions.execute(status -> {
                Notification notification = notifications.createNotification(member, "rollback", Group.ADMIN);
                assertQueued(member, notification.getId());
                status.setRollbackOnly();
                return notification.getId();
            });
            assertThat(records.findById(rolledBackId)).isEmpty();
            assertThat(queuedFor(member)).isEmpty();

            Notification saved = notifications.createNotification(member, "commit", Group.ADMIN);
            assertThat(records.findById(saved.getId())).isPresent();
            assertQueued(member, saved.getId());
        } finally {
            // This case commits both the notification and its activity event in the shared H2 database.
            transactions.executeWithoutResult(status -> {
                outbox.deleteAllInBatch(queuedFor(member));
                records.deleteByMember(member);
                members.delete(member);
            });
        }
    }

    private void assertQueued(Member member, Long notificationId) {
        List<KafkaOutboxEvent> entries = queuedFor(member);
        assertThat(entries).extracting(KafkaOutboxEvent::resolvedPayloadType)
                .containsExactlyInAnyOrder(KafkaOutboxPayloadType.NOTIFICATION, KafkaOutboxPayloadType.ACTIVITY);
        assertThat(entries).filteredOn(event -> member.getId().toString().equals(event.getEventKey()))
                .singleElement().extracting(KafkaOutboxEvent::resolvedPayloadType, KafkaOutboxEvent::getPayload)
                .containsExactly(KafkaOutboxPayloadType.NOTIFICATION, notificationId.toString());
    }

    private List<KafkaOutboxEvent> queuedFor(Member member) {
        return entityManager.createQuery("select e from KafkaOutboxEvent e where e.eventKey in :keys", KafkaOutboxEvent.class)
                .setParameter("keys", List.of(member.getId().toString(), "member:" + member.getId()))
                .getResultList();
    }
}
