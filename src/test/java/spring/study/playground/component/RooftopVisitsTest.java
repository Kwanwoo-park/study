package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import org.springframework.dao.TransientDataAccessResourceException;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarPosition;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.service.AvatarService;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RooftopVisitsTest {
    @Test
    void idleReconnectRestoresAndRetriesDeparture() {
        var room = new RooftopRoom(mock(RooftopJournal.class));
        var avatars = mock(AvatarService.class);
        var visits = new RooftopVisits(room, avatars);
        when(avatars.load(7L)).thenReturn(AvatarProfile.DEFAULT);
        visits.enter("old", 7, "주민");
        room.tick(1000);
        room.move("old", 1, 0, 1000);
        var last = position(room.tick(1100).players().get(0));
        doThrow(new TransientDataAccessResourceException("temporary")).doNothing().when(avatars).savePosition(7, last);

        visits.leave("old");
        var rejoined = visits.enter("new", 7, "주민").state().players().get(0);
        assertThat(position(rejoined)).isEqualTo(last);
        assertThat(rejoined.walking()).isFalse();
        visits.leave("old");
        visits.checkpoint();
        visits.checkpoint();
        verify(avatars, times(2)).savePosition(7, last);
        assertThat(room.pendingPosition(7)).isNull();
    }

    @Test
    void slowCheckpointPreservesLastMoveOnRefresh() throws Exception {
        var left = new CountDownLatch(1);
        var writing = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var room = new RooftopRoom(mock(RooftopJournal.class)) {
            @Override synchronized Long leave(String connection) {
                Long member = super.leave(connection);
                left.countDown();
                return member;
            }
        };
        var stored = new AtomicReference<>(AvatarProfile.DEFAULT);
        var avatars = mock(AvatarService.class);
        when(avatars.load(7L)).thenAnswer(call -> stored.get());
        doAnswer(call -> {
            writing.countDown();
            assertThat(resume.await(5, SECONDS)).isTrue();
            stored.set(new AvatarProfile(AvatarLook.DEFAULT, null, call.getArgument(1)));
            return null;
        }).when(avatars).savePosition(eq(7L), any());
        var visits = new RooftopVisits(room, avatars);
        visits.enter("old", 7, "주민");
        room.tick(1000);
        room.move("old", 1, 0, 1000);
        var first = position(room.tick(1100).players().get(0));

        var workers = Executors.newFixedThreadPool(3);
        try {
            var checkpoint = workers.submit(visits::checkpoint);
            assertThat(writing.await(5, SECONDS)).isTrue();
            var last = position(room.tick(1200).players().get(0));
            assertThat(last).isNotEqualTo(first);
            var departure = workers.submit(() -> visits.leave("old"));
            assertThat(left.await(5, SECONDS)).isTrue();
            var refresh = workers.submit(() -> visits.enter("new", 7, "주민"));
            resume.countDown();
            checkpoint.get(5, SECONDS);
            departure.get(5, SECONDS);
            assertThat(position(refresh.get(5, SECONDS).state().players().get(0))).isEqualTo(last);
            assertThat(stored.get().position()).isEqualTo(last);
            visits.checkpoint();
            verify(avatars).savePosition(7, first);
            verify(avatars).savePosition(7, last);
            verify(avatars, times(2)).savePosition(eq(7L), any());
        } finally {
            resume.countDown();
            workers.shutdownNow();
        }
    }

    private AvatarPosition position(RooftopRoom.Pose pose) {
        return new AvatarPosition(pose.x(), pose.z(), pose.angle());
    }
}
