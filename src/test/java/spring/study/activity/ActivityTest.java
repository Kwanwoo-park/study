package spring.study.activity;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import spring.study.H2JpaTest;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.notification.service.NotificationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static spring.study.activity.Activity.Kind.*;

@H2JpaTest
@Import({ActivityProjection.class, ActivityQueries.class, PostIndex.class, DiscoverPosts.class})
class ActivityTest {
    @Autowired EntityManager em;
    @Autowired ActivityProjection projection;
    @Autowired ActivityQueries queries;
    @Autowired PostIndex index;
    @Autowired DiscoverPosts discover;
    @MockitoBean MemberService members;
    @MockitoBean NotificationService notifications;
    @MockitoBean RedisTemplate<String,String> redis;

    private Member member(int id) {
        Member user = Member.builder().email("a"+id+"@example.test").name("member").pwd("test")
                .phone("0101234000"+id).birth("2000-01-01").profile("profile.png").role(Role.USER).build();
        em.persist(user);
        return user;
    }

    @Test
    void scoresAndSearchRespectUndoReplayAndCurrentVisibility() {
        Member author = member(1);
        Member reader = member(2);
        Board board = Board.builder().content("Kafka streams").member(author).build();
        Board other = Board.builder().content("Spring").member(author).build();
        em.persist(board);
        em.persist(other);
        em.flush();
        when(redis.opsForZSet()).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("offline"));
        projection.accept(Activity.of(BOARD,author.getId(),board.getId(),null),0,false);
        Activity like = Activity.of(LIKE,reader.getId(),board.getId(),null);
        assertThat(projection.accept(like,1,false)).isTrue();
        assertThat(projection.accept(like,2,true)).isFalse();
        em.flush();
        assertThat(index.suggest("ka",reader)).containsExactly("kafka");
        assertThat(discover.discover(reader,DiscoverPosts.Range.HOUR)).singleElement()
                .satisfies(hit -> assertThat(hit.boardId()).isEqualTo(board.getId()));
        assertThat(discover.discover(reader,DiscoverPosts.Range.PERSONAL)).singleElement()
                .satisfies(hit -> assertThat(hit.boardId()).isEqualTo(other.getId()));
        projection.accept(Activity.of(UNLIKE,reader.getId(),board.getId(),null),3,false);
        em.flush();
        assertThat(discover.discover(reader,DiscoverPosts.Range.HOUR)).isEmpty();
        projection.accept(Activity.of(SAVE,reader.getId(),board.getId(),null),4,false);
        board.changeVisibility(CommonVisibility.PRIVATE);
        em.flush();
        assertThat(index.suggest("ka",reader)).isEmpty();
        assertThat(discover.discover(reader,DiscoverPosts.Range.WEEK)).isEmpty();
    }

    @Test
    void stayingOnTheSamePayeeThresholdDoesNotRepeatTheAlert() {
        Member sender = member(0);
        when(members.findAdministrators()).thenReturn(java.util.List.of(sender));
        for (int i=1; i<=5; i++) {
            Member other = member(i);
            projection.accept(Activity.of(TRANSFER,sender.getId(),i,other.getId()),i,false);
            if (i==5) projection.accept(Activity.of(TRANSFER,sender.getId(),6,other.getId()),6,false);
        }
        verify(notifications,times(1)).createNotification(eq(sender),contains("송금 대상"),any(),eq("/admin/kafka#activity"));
    }

    @Test
    void reportAndPaymentSignalsAreReversibleAndReplayNeverNotifies() {
        Member source = member(0);
        Long id = source.getId();
        long first = 0;
        for (long i=1;i<=5;i++) {
            long actor = member((int)i).getId();
            if (i==1) first = actor;
            projection.accept(Activity.of(REPORT,actor,"BOARD:abc",i),i,true);
            projection.accept(Activity.of(TRANSFER,id,i,actor),i+5,true);
        }
        em.flush();
        assertThat(queries.alerts(System.currentTimeMillis())).extracting(ActivityQueries.Alert::rule)
                .containsExactlyInAnyOrder("TARGET","SPREAD");
        projection.accept(Activity.of(CLOSE_REPORT,id,"BOARD:abc",1L),11,true);
        projection.accept(Activity.of(REVERSE,id,1,first),12,true);
        projection.accept(Activity.of(TALK,id,"room",null),13,false);
        projection.accept(Activity.of(IMAGE,id,"room",null),14,false);
        em.flush();
        ActivityQueries.Summary overview = queries.summary(System.currentTimeMillis()+1);
        assertThat(overview.alerts()).isEmpty();
        assertThat(overview.chat().rooms()).isOne();
        assertThat(overview.chat().lastMinute()).isEqualTo(2);
        assertThat(overview.chat().hourly()).endsWith(2L);
        assertThat(overview.daily()).isEqualTo(6);
        verifyNoInteractions(notifications);
    }
}
