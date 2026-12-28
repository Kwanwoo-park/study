package spring.study.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import spring.study.admin.entity.IntegrationEventLogOperation;
import spring.study.admin.entity.IntegrationEventLogOutcome;
import spring.study.admin.entity.IntegrationEventLogRoute;
import spring.study.admin.service.IntegrationEventLogService;
import spring.study.admin.service.IpBlockService;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.repository.EmitterRepository;
import spring.study.common.service.EmitterService;
import spring.study.common.service.OnlineUserService;
import spring.study.common.trace.TraceFlow;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.kafka.config.KafkaOperationsProperties;
import spring.study.member.entity.Member;
import spring.study.notification.component.NotificationRealtimePublisher;
import spring.study.notification.component.NotificationRealtimeSubscriber;
import spring.study.notification.component.NotificationStreams;
import spring.study.notification.dto.NotificationReadState;
import spring.study.notification.dto.NotificationRealtimeEvent;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.Status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationRealtimeEventLogTest {
    private final RedisTemplate<String, String> redis = mock();
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final IntegrationEventLogService logs = mock(IntegrationEventLogService.class);
    private final NotificationRealtimePublisher publisher = new NotificationRealtimePublisher(
            redis, mapper, logs, new KafkaOperationsProperties(), new TraceFlow());
    private final EmitterRepository repository = new EmitterRepository();
    private final EmitterService emitters = spy(new EmitterService(repository));
    private final OnlineUserService online = mock(OnlineUserService.class);
    private final NotificationStreams streams = new NotificationStreams(emitters, online, mock(IpBlockClientAddress.class),
            mock(IpBlockService.class), mock(RefreshTokenService.class));
    private final NotificationRealtimeSubscriber subscriber = new NotificationRealtimeSubscriber(mapper, streams, logs);

    private Notification notification() {
        Notification notification = new Notification();
        notification.setId(9L);
        notification.setMember(Member.builder().id(7L).build());
        notification.setMessage("private body");
        notification.setReadStatus(Status.UNREAD);
        notification.setNotiGroup(Group.CHAT);
        return notification;
    }

    @Test
    void publishFailureStillPropagatesSoKafkaCanRetry() {
        RuntimeException failure = new IllegalStateException("Redis unavailable");
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), anyString(), anyString(), anyString()))
                .thenThrow(failure);
        assertThatThrownBy(() -> publisher.publish(notification())).isSameAs(failure);
        verify(logs).record(IntegrationEventLogRoute.REALTIME_NOTIFICATION, IntegrationEventLogOperation.PUBLISH,
                IntegrationEventLogOutcome.FAILED, 9L, 1, failure);
    }

    @Test
    void consumedEventsAndReadsReachOnlyTheOwnerAndSkipDuplicates() throws IOException {
        SseEmitter recipient = repository.save("7_a", mock(SseEmitter.class));
        SseEmitter other = repository.save("8_b", mock(SseEmitter.class));
        NotificationRealtimeEvent event = NotificationRealtimeEvent.from(notification());
        NotificationReadState read = new NotificationReadState(7L, 9L, null, null, LocalDateTime.now());

        receive(NotificationRealtimePublisher.CHANNEL, event);
        receive(NotificationRealtimePublisher.CHANNEL, event);
        verify(recipient).send(any(SseEmitter.SseEventBuilder.class));
        receive(NotificationRealtimePublisher.READ_CHANNEL, read);
        verify(recipient, times(2)).send(any(SseEmitter.SseEventBuilder.class));
        verifyNoInteractions(other);
        assertThat(repository.findCachedEvents("7")).containsExactly(event.asRead());
        verify(logs, times(2)).record(IntegrationEventLogRoute.REALTIME_NOTIFICATION, IntegrationEventLogOperation.CONSUME,
                IntegrationEventLogOutcome.SUCCESS, 9L, 1, null);
        verify(logs).record(IntegrationEventLogRoute.REALTIME_NOTIFICATION_READ, IntegrationEventLogOperation.CONSUME,
                IntegrationEventLogOutcome.SUCCESS, 9L, 1, null);
    }

    @Test
    void consumptionFailureKeepsTheNotificationIdAndRoute() throws IOException {
        RuntimeException failure = new IllegalStateException("cache unavailable");
        doThrow(failure).when(emitters).saveEventCache(eq("7"), any());
        receive(NotificationRealtimePublisher.CHANNEL, NotificationRealtimeEvent.from(notification()));
        verify(logs).record(IntegrationEventLogRoute.REALTIME_NOTIFICATION, IntegrationEventLogOperation.CONSUME,
                IntegrationEventLogOutcome.FAILED, 9L, 1, failure);
    }

    @Test
    void sendFailureThenTimeoutAndCompletionDisconnectOnlyOnce() throws IOException {
        SseEmitter emitter = mock(SseEmitter.class);
        doAnswer(call -> repository.save(call.getArgument(0), emitter)).when(emitters).addEmitter(anyString(), any());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID, "session");
        streams.open(notification().getMember(), request);
        ArgumentCaptor<Runnable> timeout = ArgumentCaptor.forClass(Runnable.class);
        ArgumentCaptor<Runnable> completion = ArgumentCaptor.forClass(Runnable.class);
        verify(emitter).onTimeout(timeout.capture());
        verify(emitter).onCompletion(completion.capture());

        doThrow(new IOException("closed")).when(emitter).send(any(SseEmitter.SseEventBuilder.class));
        receive(NotificationRealtimePublisher.CHANNEL, NotificationRealtimeEvent.from(notification()));
        assertThat(repository.findMemberEmitters("7")).isEmpty();
        timeout.getValue().run();
        completion.getValue().run();
        verify(emitters).clearMemberEvents("7");
        verify(online).disconnectWeb("7");
    }

    private void receive(String channel, Object payload) throws IOException {
        subscriber.onMessage(new DefaultMessage(channel.getBytes(StandardCharsets.UTF_8),
                mapper.writeValueAsBytes(payload)), null);
    }
}
