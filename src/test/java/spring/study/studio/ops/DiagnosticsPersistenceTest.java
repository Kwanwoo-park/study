package spring.study.studio.ops;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import spring.study.H2JpaTest;
import spring.study.board.entity.Board;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.comment.entity.Comment;
import spring.study.common.time.ServiceTime;
import spring.study.common.trace.TraceFlow;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.reply.entity.Reply;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@H2JpaTest
@Import({TraceFlow.class, ResourceHistory.class, TraceTimeline.class, UsageStatistics.class})
class DiagnosticsPersistenceTest {
    @Autowired EntityManager em;
    @Autowired UsageStatistics usage;
    @Autowired ResourceHistory history;
    @Autowired TraceTimeline traces;
    @Autowired TraceFlow flowRecorder;

    @Test void compactSeparatesDeploymentsAndExpiresOldSamples() {
        long now = System.currentTimeMillis();
        long hour = 3600000;
        long bucket = (now / hour - 26) * hour;
        sample(now - 745 * hour, "old", 100);
        sample(bucket, "a", 10, 12);
        sample(bucket + 300000, "a", 20, 4);
        sample(bucket + 600000, "b", 30);
        sample(now, "b", 40);
        history.compact(now);
        history.compact(now);
        assertThat(history.window(1)).extracting(ResourcePoint::getHeapBytes).containsExactly(40L);
        assertThat(history.window(7)).extracting(ResourcePoint::getHeapBytes).containsExactly(40L, 30L, 15L);
        List<ResourcePoint> points = history.window(30);
        assertThat(points).hasSize(3);
        assertThat(points.get(2).samples).isEqualTo(2);
        assertThat(points.get(2).gcCount).isEqualTo(4);
        assertThat(points.get(2).peakOnline).isEqualTo(12);
        assertThat(points.get(1).peakOnline).isNull();
    }

    private void sample(long at, String deploy, long heap) {
        sample(at, deploy, heap, null);
    }

    private void sample(long at, String deploy, long heap, Integer online) {
        ResourcePoint p = new ResourcePoint();
        p.sampledAt = at;
        p.deployment = deploy;
        p.heapBytes = heap;
        p.gcCount = 2;
        p.samples = 1;
        p.peakOnline = online;
        history.append(p);
    }

    @Test void usageCountsLiveContentAndKeepsMissingOnlineSamplesDistinctFromZero() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 30, 0, 9);
        LocalDateTime midnight = now.toLocalDate().atStartOfDay();
        for (int i = 0; i < 3; i++) {
            Member member = Member.builder().name("member" + i).phone("user" + i).email(i + "@example.test")
                    .pwd("unused").role(Role.USER).birth("2000-01-01").profile("test.png").build();
            em.persist(member);
            member.changeRegisterTime(midnight.minusDays(i == 0 ? 7 : 6));
        }
        for (String state : List.of("LIVE", "TRASH")) {
            Board board = Board.builder().content("content").build();
            board.setPublication(state);
            em.persist(board);
            board.changeRegisterTime(midnight);
            Comment comment = Comment.builder().board(board).comments("comment").build();
            em.persist(comment);
            comment.changeRegisterTime(midnight);
            Reply reply = Reply.builder().comment(comment).reply("reply").build();
            em.persist(reply);
            reply.changeRegisterTime(midnight);
        }
        ChatRoom room = ChatRoom.builder().name("room").roomId("room").count(1L).build();
        em.persist(room);
        for (MessageType type : MessageType.values()) {
            ChatMessage message = ChatMessage.builder().id(type.name()).room(room).type(type).message("test").build();
            em.persist(message);
            message.changeRegisterTime(midnight);
        }
        ChatMessage deleted = ChatMessage.builder().id("removed").room(room).type(MessageType.TALK).message("test").build();
        em.persist(deleted);
        deleted.changeRegisterTime(midnight);
        deleted.deleteForAll();
        long start = midnight.atZone(ServiceTime.ZONE).toInstant().toEpochMilli();
        sample(start - 1, "a", 1, 0);
        sample(start, "a", 1, 8);
        sample(start + 300000, "b", 1, 4);
        sample(start + 600000, "a", 1, 11);
        em.flush();
        em.clear();
        UsageStatistics.Trends trends = usage.trends(now);
        assertThat(trends.daily()).hasSize(7);
        assertThat(trends.daily().get(0).signupChangePercent()).isEqualTo(100.0);
        assertThat(trends.daily().get(1).signupChangePercent()).isEqualTo(-100.0);
        assertThat(trends.daily().get(6)).isEqualTo(new UsageStatistics.Day(now.toLocalDate(), 0, null, 1, 2, 1, 2));
        assertThat(trends.hourly()).hasSize(24);
        assertThat(trends.hourly().get(21).peakOnline()).isNull();
        assertThat(trends.hourly().get(22)).isEqualTo(new UsageStatistics.Hour("2026-12-29T23:00", 0));
        assertThat(trends.hourly().get(23)).isEqualTo(new UsageStatistics.Hour("2026-12-30T00:00", 8));
    }

    @Test void timelineSeparatesNestedScopesAndOmitsExpiredSteps() {
        UUID id = UUID.randomUUID();
        long now = System.currentTimeMillis();
        try (TraceFlow.Scope flow = flowRecorder.open(id.toString())) {
            assertThat(flowRecorder.link()).isEqualTo(id.toString());
            try (TraceFlow.Scope ignored = flowRecorder.open(UUID.randomUUID().toString())) {
                flowRecorder.add(now, TraceFlow.Stage.WEBSOCKET, TraceFlow.Result.FAILED);
            }
            flowRecorder.add(now, TraceFlow.Stage.KAFKA_SEND, TraceFlow.Result.RETRY);
            flowRecorder.add(now - 90000000, TraceFlow.Stage.KAFKA_SEND, TraceFlow.Result.FAILED);
            flow.http(now - 10, false);
        }
        assertThat(flowRecorder.link()).isNotEqualTo(id.toString());
        traces.flush();
        assertThat(traces.find(id).steps()).extracting(TraceStep::getStage).containsExactly("HTTP", "KAFKA_SEND");
        traces.cleanup();
        assertThat(traces.find(id).steps()).hasSize(2);
    }
}
