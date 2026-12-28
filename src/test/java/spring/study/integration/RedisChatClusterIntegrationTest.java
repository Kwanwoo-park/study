package spring.study.integration;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.*;
import org.springframework.messaging.simp.*;
import org.springframework.messaging.simp.user.*;
import org.springframework.messaging.support.*;
import spring.study.chat.component.ChatClusterRelay;
import spring.study.chat.component.SessionRevocationRelay;
import spring.study.jwt.dto.DeviceSessionRevoked;
import java.nio.file.Path;
import java.util.concurrent.LinkedBlockingQueue;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Tag("infrastructure")
class RedisChatClusterIntegrationTest {
    static class Node implements AutoCloseable {
        final ExecutorSubscribableChannel broker=new ExecutorSubscribableChannel();
        final RedisMessageListenerContainer listener=new RedisMessageListenerContainer();
        final LinkedBlockingQueue<String> received=new LinkedBlockingQueue<>();
        final SimpUserRegistry users=mock(SimpUserRegistry.class);
        final LinkedBlockingQueue<String> revoked = new LinkedBlockingQueue<>();
        final SessionRevocationRelay sessions;

        Node(RedisTestServer server) throws Exception {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            sessions = new SessionRevocationRelay(redis, event -> {
                if (event instanceof SessionRevocationRelay.RemoteClose remote) revoked.add(remote.sessionId());
            }, "cluster-test");
            ChatClusterRelay relay = new ChatClusterRelay(redis,broker,users,"cluster-test");
            broker.addInterceptor(relay);
            broker.subscribe(m->received.add(new String((byte[])m.getPayload())+"/"+SimpMessageHeaderAccessor.getSessionId(m.getHeaders())));
            listener.setConnectionFactory(server.connection());
            listener.addMessageListener(relay,new ChannelTopic("cluster-test"));
            listener.addMessageListener(sessions,new ChannelTopic(sessions.topic()));
            listener.afterPropertiesSet();
            listener.start();
        }

        void send(String path,String session,String data) {
            SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
            headers.setDestination(path);
            if (session!=null) headers.setSessionId(session);
            broker.send(MessageBuilder.createMessage(data.getBytes(),headers.getMessageHeaders()));
        }
        public void close() throws Exception { listener.destroy(); }
    }

    @Test void forwardsOnlyTheRevokedSessionWithoutEcho(@TempDir Path path) throws Exception {
        try (RedisTestServer redis = RedisTestServer.start(path, RedisTestServer.availablePort(), "no");
             Node left = new Node(redis);
             Node right = new Node(redis)) {
            String id = java.util.UUID.randomUUID().toString();
            left.sessions.publish(new DeviceSessionRevoked(id));
            assertThat(right.revoked.poll(3, SECONDS)).isEqualTo(id);
            assertThat(left.revoked.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS)).isNull();
            assertThat(right.received).isEmpty();
        }
    }

    @Test void forwardsRoomChangesOnceAndRestrictsCallsToTargetDevice(@TempDir Path path) throws Exception {
        try (RedisTestServer redis = RedisTestServer.start(path,RedisTestServer.availablePort(),"no");
            Node left = new Node(redis);
            Node right = new Node(redis)) {
            for(String value:java.util.List.of("CREATE","EDIT","DELETE","POLL_UPDATED")) {
                left.send("/sub/chat/room/a",null,value);
                assertThat(left.received.poll(3,SECONDS)).isEqualTo(value+"/null");
                assertThat(right.received.poll(3,SECONDS)).isEqualTo(value+"/null");
            }
            SimpUser callee = mock(SimpUser.class);
            when(right.users.getUser("callee")).thenReturn(callee);
            when(callee.getSession("device")).thenReturn(mock(SimpSession.class));
            left.send("/user/callee/queue/audio-call","device","OFFER");
            assertThat(right.received.poll(3,SECONDS)).isEqualTo("OFFER/device");
            right.send("/user/callee/queue/audio-call","other","ICE");
            assertThat(left.received.poll(200,java.util.concurrent.TimeUnit.MILLISECONDS)).isNull();
            assertThat(right.received).isEmpty();
        }
    }
}
