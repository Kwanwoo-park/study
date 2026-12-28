package spring.study.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import spring.study.common.config.JacksonConfig;
import spring.study.kafka.config.KafkaOperationsProperties;
import spring.study.kafka.config.KafkaTopics;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Tag("infrastructure")
class ActivityBrokerTest {
    @Test
    void readsActivityAndReplaysOnlyTheProjection() throws Exception {
        EmbeddedKafkaKraftBroker broker = new EmbeddedKafkaKraftBroker(1,1,KafkaTopics.ACTIVITY);
        broker.afterPropertiesSet();
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        ActivityProjection projection = mock(ActivityProjection.class);
        DeadLetterPublishingRecoverer recovery = mock(DeadLetterPublishingRecoverer.class);
        ActivityStream streams = new ActivityStream(
                broker.getBrokersAsString(),"test",mapper,projection,recovery,new KafkaOperationsProperties());
        ActivityReplay replay = new ActivityReplay(broker.getBrokersAsString(),"test",mapper,projection,mock(PostIndex.class));
        try (KafkaProducer<String, byte[]> writer = new KafkaProducer<>(Map.of("bootstrap.servers",broker.getBrokersAsString()),
                new StringSerializer(),new ByteArraySerializer())) {
            Activity event = Activity.personal(Activity.Kind.MEMO,1);
            writer.send(new ProducerRecord<>(KafkaTopics.ACTIVITY,event.key(),mapper.writeValueAsBytes(event))).get(15,TimeUnit.SECONDS);
            streams.start();
            verify(projection,timeout(30000)).accept(event,0,false);
            streams.stop();
            Activity pending = Activity.personal(Activity.Kind.LOGIN,1);
            writer.send(new ProducerRecord<>(KafkaTopics.ACTIVITY,pending.key(),mapper.writeValueAsBytes(pending))).get(15,TimeUnit.SECONDS);
            assertThat(replay.start(1)).isTrue();
            verify(projection,timeout(15000)).accept(event,0,true);
            for (int i=0; i<100 && replay.status().state().equals("RUNNING");i++) Thread.sleep(50);
            assertThat(replay.status()).isEqualTo(new ActivityReplay.Status("DONE",1,0,0,0));
            verify(projection,never()).accept(eq(pending),anyLong(),anyBoolean());
            verifyNoInteractions(recovery);
        } finally {
            replay.stop();
            streams.stop();
            broker.destroy();
        }
    }
}
