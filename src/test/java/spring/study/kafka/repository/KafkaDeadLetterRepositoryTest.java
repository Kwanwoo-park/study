package spring.study.kafka.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import spring.study.H2JpaTest;
import spring.study.kafka.config.KafkaOperationsProperties;
import spring.study.kafka.dto.KafkaDeadLetterEntry;
import spring.study.kafka.dto.KafkaDeadLetterListing;
import spring.study.kafka.dto.KafkaDeadLetterMetadataDto;
import spring.study.kafka.entity.KafkaDeadLetter;
import spring.study.kafka.entity.KafkaDeadLetterStatus;
import spring.study.kafka.service.KafkaDeadLetterService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;

@H2JpaTest
@Import({KafkaDeadLetterService.class, KafkaOperationsProperties.class})
class KafkaDeadLetterRepositoryTest {
    @Autowired KafkaDeadLetterRepository repository;
    @Autowired KafkaDeadLetterService service;

    @Test
    void sameOffsetCanFailIndependentlyForWebAndPush() {
        for (String channel : List.of("WEB","PUSH")) {
            repository.saveAndFlush(KafkaDeadLetter.builder().topic("topic2").partition(0).offset(7)
                    .channel(channel).payload(new byte[]{1}).build());
        }
        assertThat(service.list(KafkaDeadLetterStatus.NEW,null).entries()).extracting(KafkaDeadLetterEntry::channel)
                .containsExactly("PUSH","WEB");
    }

    @Test
    void storesRawPayloadListsMetadataAndSelectsOnlyRequestedReplays() {
        byte[] raw = new byte[] {0, 1, -1, 20};
        KafkaDeadLetter event = repository.saveAndFlush(new KafkaDeadLetter("topic", 0, 7, "key", "outbox-1", raw, "BadPayload"));
        assertThat(repository.existsBySourceTopicAndSourcePartitionAndSourceOffset("topic", 0, 7)).isTrue();
        List<KafkaDeadLetterMetadataDto> page = repository.findRecent(KafkaDeadLetterStatus.NEW,
                null, PageRequest.of(0, 30)).getContent();
        assertThat(page).hasSize(1);
        assertThat(page.get(0).payloadAvailable()).isTrue();
        assertThat(KafkaDeadLetterEntry.from(page.get(0)).replayable()).isTrue();
        assertThat(repository.findForUpdateByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(KafkaDeadLetterStatus.REPLAY_PENDING, LocalDateTime.now(), PageRequest.of(0, 10))).isEmpty();
        event.requestReplay(1L); repository.flush();
        List<KafkaDeadLetter> pending = repository.findForUpdateByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(KafkaDeadLetterStatus.REPLAY_PENDING, LocalDateTime.now().plusSeconds(1), PageRequest.of(0, 10));
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).getPayload()).containsExactly(raw);
        assertThatThrownBy(() -> event.requestReplay(1L)).isInstanceOf(IllegalStateException.class);
        event.replayed(); repository.flush();
        KafkaDeadLetterListing replayed = service.list(KafkaDeadLetterStatus.REPLAYED, null);
        assertThat(replayed.entries().get(0).replayable()).isFalse();
        assertThat(service.list(KafkaDeadLetterStatus.REPLAYED, event.getId()).entries()).isEmpty();
    }

    @Test
    void aFullFinalPageDoesNotAdvertiseAnotherPageOrRepeatTheBoundary() {
        for (int offset = 0; offset < 60; offset++) {
            repository.save(new KafkaDeadLetter("topic", 0, offset, "key", "event-" + offset, null, "BadPayload"));
        }
        KafkaDeadLetterListing first = service.list(KafkaDeadLetterStatus.NEW, null);
        assertThat(first.entries()).hasSize(30);
        assertThat(first.nextBeforeId()).isEqualTo(first.entries().get(29).id());
        KafkaDeadLetterListing last = service.list(KafkaDeadLetterStatus.NEW, first.nextBeforeId());
        assertThat(last.entries()).hasSize(30);
        assertThat(last.nextBeforeId()).isNull();
        assertThat(Stream.concat(first.entries().stream(), last.entries().stream()))
                .extracting(KafkaDeadLetterEntry::offset)
                .containsExactlyElementsOf(LongStream.range(0, 60).map(i -> 59 - i).boxed().toList());
    }
}
