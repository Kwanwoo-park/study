package spring.study.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import spring.study.common.config.JacksonConfig;
import spring.study.kafka.config.KafkaOperationsProperties;
import spring.study.kafka.config.KafkaTopics;

import static org.mockito.Mockito.*;

class ActivityStreamTest {
    @Test
    void projectsValidRecordsAndQuarantinesMalformedOnesWithoutBlockingTheNextOffset() throws Exception {
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        ActivityProjection projection = mock(ActivityProjection.class);
        DeadLetterPublishingRecoverer recovery = mock(DeadLetterPublishingRecoverer.class);
        ActivityStream streams = new ActivityStream(
                "localhost:9092","test",mapper,projection,recovery,new KafkaOperationsProperties());
        try (TopologyTestDriver driver = new TopologyTestDriver(streams.topology())) {
            TestInputTopic<String, byte[]> input = driver.createInputTopic(
                    KafkaTopics.ACTIVITY,new StringSerializer(),new ByteArraySerializer());
            input.pipeInput("invalid",new byte[]{1});
            Activity event = Activity.personal(Activity.Kind.DIARY,42);
            input.pipeInput(event.key(),new JacksonConfig().kafkaJsonMapper().writeValueAsBytes(event));
            verify(recovery).accept(argThat(record -> record.offset()==0),any(Exception.class));
            verify(projection).accept(event,1,false);
        }
    }
}
