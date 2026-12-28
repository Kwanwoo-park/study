package spring.study.activity;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import spring.study.H2JpaTest;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.board.entity.Board;
import spring.study.common.config.JacksonConfig;
import spring.study.common.trace.TraceFlow;
import spring.study.kafka.component.MessageProducer;
import spring.study.kafka.config.KafkaTopics;
import spring.study.kafka.entity.KafkaOutboxEvent;
import spring.study.kafka.repository.KafkaOutboxEventRepository;
import spring.study.member.entity.Member;
import spring.study.notification.dto.NotificationDispatch;
import spring.study.studio.social.Mention;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@H2JpaTest
@Import({TraceFlow.class, JacksonConfig.class, MessageProducer.class})
class ActivityOutboxTest {
    @Autowired KafkaOutboxEventRepository outbox;
    @Autowired ApplicationEventPublisher events;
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
}
