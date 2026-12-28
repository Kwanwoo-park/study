package spring.study.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import spring.study.H2JpaTest;
import spring.study.activity.*;
import spring.study.board.entity.Board;
import spring.study.common.cache.Rankings;
import spring.study.common.cache.StudyCache;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.OnlineUserService;
import spring.study.common.time.ServiceTime;
import spring.study.follow.entity.Follow;
import spring.study.kafka.component.MessageProducer;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.studio.project.ProjectEditors;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static spring.study.activity.Activity.Kind.*;
import static spring.study.activity.SearchMemory.Action.*;

@Tag("infrastructure")
@H2JpaTest
@org.springframework.test.context.TestPropertySource(properties = {
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
class RedisFeaturesIntegrationTest {
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;

    @Test
    void leasesRankingsAndSessions(@TempDir Path directory) throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory,RedisTestServer.availablePort(),"no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            StudyCache cache = new StudyCache(redis,new ObjectMapper());
            assertThat(cache.read("test:1",20,Long.class,() -> 7L)).isEqualTo(7);
            assertThat(cache.read("test:1",20,Long.class,() -> 8L)).isEqualTo(7);
            assertThat(cache.stats().get("test").hits()).isOne();
            assertThat(cache.stats().get("test").sampleBytes()).isPositive();
            cache.read("test:2",10,Long.class,() -> {
                cache.invalidate("test:2");
                return 3L;
            });
            assertThat(cache.read("test:2",10,Long.class,() -> 4L)).isEqualTo(4);
            Duration ttl = Duration.ofSeconds(30);
            MessageProducer producer = org.mockito.Mockito.mock(MessageProducer.class);
            for (int i=0;i<2;i++) {
                ViewRecorder recorder = new ViewRecorder(producer);
                ReflectionTestUtils.setField(recorder,"cache",cache);
                recorder.record(new ViewRecorder.View(123,42,true));
            }
            org.mockito.Mockito.verify(producer).view(org.mockito.ArgumentMatchers.any());
            assertThat(redis.getExpire("study:view:123:42")).isBetween(590L,600L);
            assertThat(cache.claim("test-lock","original",ttl)).isTrue();
            cache.release("test-lock","expired");
            assertThat(cache.claim("test-lock","other",ttl)).isFalse();
            cache.runScheduled("job",ttl,() -> cache.runScheduled("job",ttl,() -> fail("duplicate")));
            Rankings ranks = new Rankings(redis,cache);
            List<Rankings.Score> tied = List.of(new Rankings.Score(9,3),new Rankings.Score(10,3));
            assertThat(ranks.top("test",10,() -> tied)).isEqualTo(tied);
            assertThat(ranks.top("test",10,List::of)).isEqualTo(tied);
            ranks.invalidate("test");
            assertThat(ranks.top("test",10,List::of)).isEmpty();
            ProjectEditors editors = new ProjectEditors(redis);
            UUID one = UUID.randomUUID();
            UUID two = UUID.randomUUID();
            editors.update(1,7,new ProjectEditors.Session(one,true));
            editors.update(1,7,new ProjectEditors.Session(two,true));
            editors.update(1,7,new ProjectEditors.Session(one,false));
            assertThat(editors.update(1,8,new ProjectEditors.Session(one,true))).containsExactly(7L);
            editors.update(1,7,new ProjectEditors.Session(two,false));
            assertThat(editors.update(1,8,new ProjectEditors.Session(one,true))).isEmpty();
            OnlineUserService online = new OnlineUserService(redis);
            online.connectWeb("1");
            online.markMobileActive(1L);
            online.markMobileActive(2L);
            assertThat(online.countOnline()).isEqualTo(2);
            online.disconnectWeb("1");
            assertThat(online.countOnline()).isEqualTo(2);
            online.markMobileInactive(1L);
            assertThat(online.countOnline()).isEqualTo(1);
        }
    }

    private Member member(int id) {
        Member user = Member.builder().email("a"+id+"@example.test").name("member" + id).pwd("test")
                .phone("0101234000"+id).birth("2000-01-01").profile("profile.png").role(Role.USER).build();
        user.changeVisibility(CommonVisibility.PUBLIC);
        em.persist(user);
        return user;
    }

    @Test
    void privateActivityAndLiveWindows(@TempDir Path directory) throws Exception {
        try (RedisTestServer server = RedisTestServer.start(directory,RedisTestServer.availablePort(),"no")) {
            StringRedisTemplate redis = new StringRedisTemplate(server.connection());
            StudyCache cache = new StudyCache(redis,new ObjectMapper());
            DiscoverPosts posts = new DiscoverPosts(db,em,redis);
            ReflectionTestUtils.setField(posts,"cache",cache);
            ActivitySignals signals = new ActivitySignals(redis,posts,cache);
            SearchMemory history = new SearchMemory(redis,em);
            Member me = member(1);
            Member other = member(2);
            Member author = member(3);
            Board board = Board.builder().content("Kafka news").member(author).build();
            em.persist(board);
            em.flush();
            db.update("insert into activity_search_term (board_id,term) values (?,?)", board.getId(),"kafka");
            SearchMemory.Change search = new SearchMemory.Change(SEARCH,"Kafka");
            assertThat(history.history(me,search).searches()).isEmpty();
            assertThat(redis.opsForSet().members("study:trend:" + ServiceTime.today() + ":" + me.getId()))
                    .hasSize(1).doesNotContain("kafka");
            assertThat(history.history(other,search).popular()).isEmpty();
            assertThat(history.history(other,search).popular()).isEmpty();
            assertThat(history.history(author,search).popular()).hasSize(1);
            history.history(me,new SearchMemory.Change(ENABLE,null));
            history.view(new ViewRecorder.View(me.getId(),board.getId(),false));
            assertThat(history.history(me,null).posts()).isEmpty();
            history.view(new ViewRecorder.View(me.getId(),board.getId(),true));
            assertThat(history.history(me,search).searches()).containsExactly("kafka");
            assertThat(history.history(me,null).posts()).hasSize(1);
            assertThat(history.history(me,new SearchMemory.Change(CLEAR,null)).posts()).isEmpty();
            assertThat(history.history(me,new SearchMemory.Change(DISABLE,null)).enabled()).isFalse();
            DiscoverPosts.Range range = DiscoverPosts.Range.HOUR;
            assertThat(posts.discover(me,range)).isEmpty();
            int offset = 0;
            for (Activity.Kind kind : List.of(LIKE,UNLIKE)) {
                Activity event = Activity.of(kind,me.getId(),board.getId(),null);
                db.update("insert into activity_event(event_id,actor,kind,subject,occurred_at,source_offset) values(?,?,?,?,?,?)",
                        event.eventId(),me.getId(),kind.name(),event.subject(),event.occurredAt(),++offset);
                signals.projected(new ActivitySignals.Projected(event));
                signals.projected(new ActivitySignals.Projected(event));
                assertThat(posts.discover(me,range)).hasSize(kind==LIKE ? 1 : 0);
            }
            assertThat(signals.days(me.getId())).containsExactly(ServiceTime.today().getDayOfMonth());
            assertThat(signals.estimates().orElseThrow().daily()).isOne();
            for (int i=1;i<=5;i++) {
                signals.projected(new ActivitySignals.Projected(Activity.of(REPORT,i,"BOARD:1",(long)i)));
                signals.projected(new ActivitySignals.Projected(Activity.of(TRANSFER,i,i,88L)));
            }
            assertThat(signals.estimates().orElseThrow().reportSignals()).isOne();
            assertThat(signals.estimates().orElseThrow().transferSignals()).isOne();
            signals.projected(new ActivitySignals.Projected(Activity.of(CLOSE_REPORT,3,"BOARD:1",3L)));
            signals.projected(new ActivitySignals.Projected(Activity.of(REVERSE,3,3,88L)));
            assertThat(signals.estimates().orElseThrow().reportSignals()).isZero();
            assertThat(signals.estimates().orElseThrow().transferSignals()).isZero();
            board.changeVisibility(CommonVisibility.PRIVATE);
            em.persist(Follow.builder().follower(me).following(author).build());
            em.persist(Follow.builder().follower(other).following(author).build());
            for (int id=4;id<=9;id++) em.persist(Follow.builder().follower(member(id)).following(author).build());
            em.flush();
            assertThat(history.history(me,null).popular()).isEmpty();
            PeopleDiscovery people = new PeopleDiscovery(em,redis,cache);
            assertThat(people.suggest(me)).hasSize(6);
            assertThat(redis.opsForSet().size("study:following:"+me.getId())).isOne();
            other.changeVisibility(CommonVisibility.PRIVATE);
            assertThat(people.suggest(me)).extracting(PeopleDiscovery.Person::id).doesNotContain(other.getId());
        }
    }
}
