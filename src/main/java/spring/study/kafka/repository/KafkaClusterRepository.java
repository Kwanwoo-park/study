package spring.study.kafka.repository;

import org.apache.kafka.clients.admin.*;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.Node;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.TopicPartitionInfo;
import org.apache.kafka.common.config.ConfigResource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import spring.study.kafka.config.KafkaTopics;
import spring.study.kafka.dto.*;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Repository
public class KafkaClusterRepository {
    // Metadata organization references Provectus Kafka UI; see docs/kafka-ui-reference.md.
    private static final List<String> VISIBLE_CONFIGS = List.of("cleanup.policy", "retention.ms", "retention.bytes", "min.insync.replicas", "max.message.bytes", "segment.bytes");
    private static final String QUERY_ERROR = "Kafka 메타데이터 일부를 조회하지 못했습니다. 연결·토픽·조회 권한을 확인해 주세요.";
    private final Admin admin;
    private final String group;
    private KafkaBrokerSnapshot cached;
    private long cacheExpires;

    public KafkaClusterRepository(Admin admin, @Value("${group-id}") String group) {
        this.admin = admin;
        this.group = group;
    }

    public synchronized KafkaBrokerSnapshot snapshot() {
        if (cached != null && System.nanoTime() < cacheExpires)
            return cached;

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);

        try {
            cached = load(deadline);
        } catch (RuntimeException exception) {
            cached = new KafkaBrokerSnapshot(Instant.now(), QUERY_ERROR, null, null,
                    List.of(), List.of(), List.of(), List.of(), null, List.of(QUERY_ERROR));
        }
        cacheExpires = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        return cached;
    }

    private KafkaBrokerSnapshot load(long deadline) {
        List<String> warnings = new ArrayList<>();
        List<String> groupIds = List.of(group, group + ".push", group + KafkaTopics.STREAM_GROUP, group + ".dead-letter-store");
        DescribeClusterResult cluster = admin.describeCluster();
        Map<String, KafkaFuture<TopicDescription>> descriptions = admin.describeTopics(KafkaTopics.ALL).topicNameValues();
        List<ConfigResource> resources = KafkaTopics.ALL.stream().map(name -> new ConfigResource(ConfigResource.Type.TOPIC, name)).toList();
        Map<ConfigResource, KafkaFuture<Config>> configs = admin.describeConfigs(resources).values();
        Map<String, KafkaFuture<ConsumerGroupDescription>> groups = admin.describeConsumerGroups(groupIds).describedGroups();
        Map<String, KafkaFuture<Map<TopicPartition, OffsetAndMetadata>>> offsetQueries = new LinkedHashMap<>();

        groupIds.forEach(id -> offsetQueries.put(id, admin.listConsumerGroupOffsets(id).partitionsToOffsetAndMetadata()));

        Map<String, TopicDescription> topics = readTopics(descriptions, deadline, warnings);
        List<TopicPartition> partitions = topics.values().stream()
                .flatMap(topic -> topic.partitions().stream().map(
                        partition -> new TopicPartition(topic.name(), partition.partition())))
                .toList();
        KafkaFuture<Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo>> startsQuery = queryOffsets(partitions, OffsetSpec.earliest());
        KafkaFuture<Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo>> endsQuery = queryOffsets(partitions, OffsetSpec.latest());
        Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> starts = await(startsQuery, deadline, "시작 오프셋을 조회할 수 없습니다.", warnings);
        Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends = await(endsQuery, deadline, "최신 오프셋을 조회할 수 없습니다.", warnings);

        String clusterId = await(cluster.clusterId(), deadline, "클러스터 ID를 조회할 수 없습니다.", warnings);
        Collection<Node> nodes = await(cluster.nodes(), deadline, "브로커 목록을 조회할 수 없습니다.", warnings);
        Node controller = await(cluster.controller(), deadline, "컨트롤러를 조회할 수 없습니다.", warnings);
        Integer controllerId = nodeId(controller);
        List<KafkaTopicSnapshot> snapshots = readTopicSnapshots(topics, configs, starts, ends, deadline, warnings);
        List<KafkaBrokerInfo> brokers = brokerInfo(nodes, controllerId, snapshots);
        List<KafkaConsumerGroupInfo> consumers = new ArrayList<>();

        for (String id : groupIds) {
            ConsumerGroupDescription description = await(groups.get(id), deadline, id + ": 그룹 상태를 조회할 수 없습니다.", warnings);
            Map<TopicPartition, OffsetAndMetadata> committed = await(offsetQueries.get(id), deadline, id + ": 소비 위치를 조회할 수 없습니다.", warnings);

            consumers.add(consumer(id, description, committed, snapshots, warnings));
        }

        List<KafkaPartitionLag> lags = consumers.stream().flatMap(consumer -> consumer.lags().stream()).toList();
        boolean complete = topics.size() == KafkaTopics.ALL.size() && !lags.isEmpty() && lags.stream().allMatch(lag -> lag.lag() != null);
        Long totalLag = complete ? lags.stream().mapToLong(KafkaPartitionLag::lag).sum() : null;
        String error = nodes == null || topics.size() != KafkaTopics.ALL.size() ? QUERY_ERROR : null;

        return new KafkaBrokerSnapshot(Instant.now(), error, clusterId, controllerId, brokers, List.copyOf(snapshots), List.copyOf(consumers), lags, totalLag, List.copyOf(warnings));
    }

    private Map<String, TopicDescription> readTopics(Map<String, KafkaFuture<TopicDescription>> descriptions,
                                                    long deadline, List<String> warnings) {
        Map<String, TopicDescription> topics = new LinkedHashMap<>();
        for (String name : KafkaTopics.ALL) {
            TopicDescription topic = await(descriptions.get(name), deadline, name + ": 토픽 정보를 조회할 수 없습니다.", warnings);
            if (topic != null) topics.put(name, topic);
        }
        return topics;
    }

    private KafkaFuture<Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo>> queryOffsets(
            List<TopicPartition> partitions, OffsetSpec offset) {
        if (partitions.isEmpty()) return KafkaFuture.completedFuture(Map.of());

        Map<TopicPartition, OffsetSpec> request = new HashMap<>();
        partitions.forEach(partition -> request.put(partition, offset));
        return admin.listOffsets(request).all();
    }

    private List<KafkaTopicSnapshot> readTopicSnapshots(Map<String, TopicDescription> topics,
                                                       Map<ConfigResource, KafkaFuture<Config>> configs,
                                                       Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> starts,
                                                       Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends,
                                                       long deadline, List<String> warnings) {
        List<KafkaTopicSnapshot> snapshots = new ArrayList<>();
        for (String name : KafkaTopics.ALL) {
            TopicDescription topic = topics.get(name);
            if (topic == null) {
                snapshots.add(new KafkaTopicSnapshot(name, List.of(), Map.of(), "토픽 정보를 조회할 수 없습니다."));
                continue;
            }

            ConfigResource resource = new ConfigResource(ConfigResource.Type.TOPIC, name);
            Config config = await(configs.get(resource), deadline, name + ": 보관 정책을 조회할 수 없습니다.", warnings);
            List<KafkaPartitionHealth> partitions = topic.partitions().stream()
                    .sorted(Comparator.comparingInt(TopicPartitionInfo::partition))
                    .map(partition -> {
                        TopicPartition key = new TopicPartition(name, partition.partition());
                        return new KafkaPartitionHealth(partition.partition(), nodeId(partition.leader()),
                                partition.replicas().stream().map(Node::id).toList(),
                                partition.isr().stream().map(Node::id).toList(), offset(starts, key), offset(ends, key));
                    }).toList();
            String error = config == null ? "토픽 설정을 조회할 수 없습니다." : null;
            snapshots.add(new KafkaTopicSnapshot(name, partitions, visibleConfigs(config), error));
        }
        return snapshots;
    }

    private Map<String, String> visibleConfigs(Config config) {
        if (config == null) return Map.of();

        Map<String, String> visible = new LinkedHashMap<>();
        for (String key : VISIBLE_CONFIGS) {
            ConfigEntry entry = config.get(key);
            if (entry != null && !entry.isSensitive() && entry.value() != null) visible.put(key, entry.value());
        }
        return Map.copyOf(visible);
    }

    private List<KafkaBrokerInfo> brokerInfo(Collection<Node> nodes, Integer controllerId, List<KafkaTopicSnapshot> topics) {
        if (nodes == null) return List.of();

        List<KafkaPartitionHealth> partitions = topics.stream().flatMap(topic -> topic.partitions().stream()).toList();
        return nodes.stream()
                .sorted(Comparator.comparingInt(Node::id))
                .map(node -> new KafkaBrokerInfo(node.id(), node.host(), node.port(), node.rack(),
                        Objects.equals(controllerId, node.id()),
                        partitions.stream().filter(partition -> Objects.equals(partition.leader(), node.id())).count(),
                        partitions.stream().filter(partition -> partition.replicas().contains(node.id())).count()))
                .toList();
    }

    private Integer nodeId(Node node) {
        return node == null || node.id() < 0 ? null : node.id();
    }

    private KafkaConsumerGroupInfo consumer(String id, ConsumerGroupDescription description, Map<TopicPartition, OffsetAndMetadata> committed, List<KafkaTopicSnapshot> topics, List<String> warnings) {
        List<KafkaConsumerMemberInfo> members = consumerMembers(description);
        Set<TopicPartition> assigned = new HashSet<>();
        if (description != null)
            description.members().forEach(member -> assigned.addAll(member.assignment().topicPartitions()));

        boolean deadLetterGroup = id.equals(group + ".dead-letter-store");
        boolean missingExpectedPartitions = false;
        List<KafkaPartitionLag> lags = new ArrayList<>();
        for (KafkaTopicSnapshot topic : topics) {
            String topicName = topic.topic();
            boolean expected = deadLetterGroup ? topicName.endsWith(".DLT")
                    : id.equals(group + ".push") ? KafkaTopics.NOTIFICATION.equals(topicName)
                    : id.equals(group + KafkaTopics.STREAM_GROUP) ? KafkaTopics.ACTIVITY.equals(topicName)
                    : KafkaTopics.CHAT.equals(topicName) || KafkaTopics.NOTIFICATION.equals(topicName);
            if (expected && topic.partitions().isEmpty()) missingExpectedPartitions = true;

            for (KafkaPartitionHealth partition : topic.partitions()) {
                TopicPartition key = new TopicPartition(topicName, partition.partition());
                boolean hasCommit = committed != null && committed.containsKey(key);
                if (!expected && !assigned.contains(key) && !hasCommit) continue;

                OffsetAndMetadata position = hasCommit ? committed.get(key) : null;
                Long current = position == null ? null : position.offset();
                Long lag = committed == null ? null : calculateLag(partition, current);
                if (lag == null) {
                    warnings.add(id + " / " + topicName + " / " + partition.partition()
                            + ": 유효한 소비 위치 또는 오프셋 범위가 없어 지연을 계산할 수 없습니다.");
                }

                lags.add(new KafkaPartitionLag(topicName, partition.partition(), id, current, partition.endOffset(), lag));
            }
        }

        boolean complete = !missingExpectedPartitions && !lags.isEmpty() && lags.stream().allMatch(lag -> lag.lag() != null);
        Long total = complete ? lags.stream().mapToLong(KafkaPartitionLag::lag).sum() : null;

        return new KafkaConsumerGroupInfo(id, description == null ? "UNKNOWN" : description.groupState().name(),
                description == null || description.coordinator() == null ? null : description.coordinator().id(),
                description == null ? null : description.partitionAssignor(), description == null ? null : members.size(), total,
                members, List.copyOf(lags), description == null || committed == null ? "소비자 그룹 정보를 일부 조회할 수 없습니다." : null);
    }

    private List<KafkaConsumerMemberInfo> consumerMembers(ConsumerGroupDescription description) {
        if (description == null) return List.of();
        return description.members().stream()
                .sorted(Comparator.comparing(MemberDescription::consumerId))
                .map(member -> {
                    List<String> partitions = member.assignment().topicPartitions().stream()
                            .filter(key -> KafkaTopics.ALL.contains(key.topic()))
                            .sorted(Comparator.comparing(TopicPartition::topic).thenComparingInt(TopicPartition::partition))
                            .map(key -> key.topic() + " / " + key.partition())
                            .toList();
                    return new KafkaConsumerMemberInfo(member.consumerId(), member.clientId(), member.host(), partitions);
                })
                .toList();
    }

    private Long calculateLag(KafkaPartitionHealth partition, Long current) {
        Long start = partition.startOffset();
        Long end = partition.endOffset();
        if (start == null || end == null || start > end) return null;
        if (current == null) return start.equals(end) ? 0L : null;
        return current >= start && current <= end ? end - current : null;
    }

    private Long offset(Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> offsets, TopicPartition key) {
        return offsets == null || offsets.get(key) == null ? null : offsets.get(key).offset();
    }

    private <T> T await(KafkaFuture<T> future, long deadline, String warning, List<String> warnings) {
        try {
            return future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (Exception exception) {
            if (exception instanceof InterruptedException)
                Thread.currentThread().interrupt();

            warnings.add(warning);

            return null;
        }
    }
}
