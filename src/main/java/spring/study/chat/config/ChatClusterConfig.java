package spring.study.chat.config;

import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.*;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import spring.study.chat.component.ChatClusterRelay;
import spring.study.chat.component.SessionRevocationRelay;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="study.chat.cluster.enabled",havingValue="true")
public class ChatClusterConfig {
    @Bean
    ThreadPoolTaskExecutor chatRelayExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("chat-relay-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(4096);
        return executor;
    }

    @Bean
    RedisMessageListenerContainer chatClusterListener(RedisConnectionFactory connection,StringRedisTemplate redis,
            SessionRevocationRelay revocations,
            @Qualifier("brokerChannel") AbstractMessageChannel broker,SimpUserRegistry users,
            @Qualifier("chatRelayExecutor") ThreadPoolTaskExecutor executor,
            @Value("${study.chat.cluster.topic:study:chat:cluster:v1}") String topic) {
        ChatClusterRelay relay = new ChatClusterRelay(redis,broker,users,topic);
        broker.addInterceptor(relay);
        RedisMessageListenerContainer listener = new RedisMessageListenerContainer();
        listener.setConnectionFactory(connection);
        listener.setTaskExecutor(executor);
        listener.setSubscriptionExecutor(new org.springframework.core.task.SimpleAsyncTaskExecutor("chat-subscription-"));
        listener.addMessageListener(relay,new ChannelTopic(topic));
        listener.addMessageListener(revocations,new ChannelTopic(revocations.topic()));
        return listener;
    }
}
