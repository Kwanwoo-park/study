package spring.study.studio;

import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.studio.social.RoomAccess;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("benchmark")
@DataJpaTest(showSql = false, properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.stat=OFF", "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"})
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import(RoomAccess.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RoomListBenchmark {
    static final int WORKERS = 4, ITERATIONS = 40, ROOMS = 25;
    @Autowired EntityManager em;
    @Autowired RoomAccess access;
    @Autowired PlatformTransactionManager manager;
    TransactionTemplate read;
    Member viewer;

    @Test void compareRoomLists() throws Exception {
        viewer = new TransactionTemplate(manager).execute(tx -> {
            Member owner = member(0);
            for (int i = 1; i <= ROOMS; i++) {
                Member peer = member(i);
                ChatRoom room = ChatRoom.builder().roomId("direct-" + i)
                        .name(owner.getEmail() + " " + peer.getEmail()).count(2L).build();
                em.persist(room);
                for (Member person : List.of(owner, peer)) em.persist(ChatRoomMember.builder().room(room).member(person).build());
            }
            return owner;
        });
        read = new TransactionTemplate(manager);
        read.setReadOnly(true);
        List<RoomAccess.Room> expected = fetch(false);
        assertThat(expected).hasSize(ROOMS).isEqualTo(fetch(true));
        ExecutorService pool = Executors.newFixedThreadPool(WORKERS);
        try {
            for (int n = 0; n < 20; n++) {
                fetch(false);
                fetch(true);
            }
            measure(pool, false, expected);
            measure(pool, true, expected);
        } finally {
            pool.shutdownNow();
        }
    }

    private Member member(int index) {
        Member m = Member.builder().email("peer" + index + "@example.test").name("peer" + index).pwd("test-hash")
                .phone(String.format(Locale.ROOT, "010%08d", index)).birth("2000-01-01").profile("profile.png").role(Role.USER).build();
        em.persist(m);
        return m;
    }

    private List<RoomAccess.Room> fetch(boolean optimized) {
        return read.execute(tx -> {
            if (optimized) return access.rooms(viewer);
            // Prior room-list algorithm; break last-chat ties consistently in both versions.
            return em.createQuery("select c.room from ChatRoomMember c where c.member=:me order by c.room.lastChatTime desc, c.room.id desc", ChatRoom.class)
                    .setParameter("me", viewer).getResultList().stream().map(room -> {
                        String peer = em.createQuery(
                                "select c.member from ChatRoomMember c where c.room=:room order by c.member.name", Member.class)
                                .setParameter("room", room).getResultList().stream().filter(m -> !m.getId().equals(viewer.getId()))
                                .map(Member::getName).findFirst().orElse("대화방");
                        return new RoomAccess.Room(room.getRoomId(), peer);
                    }).toList();
        });
    }

    private void measure(ExecutorService pool, boolean optimized, List<RoomAccess.Room> expected) throws Exception {
        Statistics stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        long[] times = new long[WORKERS * ITERATIONS];
        CountDownLatch ready = new CountDownLatch(WORKERS);
        CountDownLatch start = new CountDownLatch(1);
        ArrayList<Future<?>> results = new ArrayList<>();
        for (int w = 0; w < WORKERS; w++) {
            int offset = w * ITERATIONS;
            results.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                for (int i = 0; i < ITERATIONS; i++) {
                    long t = System.nanoTime();
                    List<RoomAccess.Room> rooms = fetch(optimized);
                    times[offset + i] = System.nanoTime() - t;
                    if (!expected.equals(rooms)) throw new AssertionError("Room list mismatch");
                }
                return null;
            }));
        }
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        long begin = System.nanoTime();
        start.countDown();
        for (Future<?> result : results) result.get(60, TimeUnit.SECONDS);
        long elapsed = System.nanoTime() - begin;
        Arrays.sort(times);
        long statements = stats.getPrepareStatementCount();
        System.out.printf(Locale.ROOT, "BENCH %s workers=%d rooms=%d requests=%d sql=%d p50=%.2fms p95=%.2fms throughput=%.1f/s%n",
                optimized ? "projection" : "per-room", WORKERS, ROOMS, times.length, statements,
                times[times.length / 2 - 1] / 1e6, times[times.length * 95 / 100 - 1] / 1e6, times.length * 1e9 / elapsed);
        assertThat(statements).isEqualTo((long) times.length * (optimized ? 1 : ROOMS + 1));
    }
}
