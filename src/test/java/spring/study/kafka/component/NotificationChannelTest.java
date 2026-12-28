package spring.study.kafka.component;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.common.trace.TraceFlow;
import spring.study.kafka.config.KafkaTopics;
import spring.study.notification.component.NotificationRealtimePublisher;
import spring.study.notification.entity.Notification;
import spring.study.notification.push.PushDelivery;
import spring.study.notification.service.NotificationService;

import static org.mockito.Mockito.*;

class NotificationChannelTest {
    @Test
    void replayOnlyRunsTheFailedChannel() {
        NotificationRealtimePublisher web = mock(NotificationRealtimePublisher.class);
        PushDelivery push = mock(PushDelivery.class);
        NotificationService notifications = mock(NotificationService.class);
        MessageConsumer consumer = new MessageConsumer(null,null,null,null,web,mock(IntegrationEventLogService.class),
                notifications,push,mock(TraceFlow.class));
        Notification current = mock(Notification.class);
        when(current.getId()).thenReturn(5L);
        when(notifications.findForDelivery(5L)).thenReturn(current);
        ConsumerRecord<String, Notification> record = new ConsumerRecord<>(KafkaTopics.NOTIFICATION,0,1,"user",current);
        consumer.consumePush(record);
        verifyNoInteractions(push);
        record.headers().add(KafkaTopics.SPLIT_DELIVERY,new byte[]{1});
        consumer.consumeNotification(record);
        verifyNoInteractions(push);
        verify(web).publish(current,null);
        record.headers().add(KafkaTopics.REPLAY_CHANNEL,"PUSH".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        consumer.consumeNotification(record);
        consumer.consumePush(record);
        verify(push).deliver(current);
        verifyNoMoreInteractions(web);
    }
}
