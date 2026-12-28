package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import org.springframework.dao.TransientDataAccessResourceException;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarPosition;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.service.AvatarService;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RooftopVisitsTest {
    @Test
    void idleReconnectRestoresAndRetriesDeparture() {
        RooftopRoom room = new RooftopRoom(mock(RooftopJournal.class));
        AvatarService avatars = mock(AvatarService.class);
        RooftopVisits visits = new RooftopVisits(room, avatars);
        when(avatars.load(7L)).thenReturn(AvatarProfile.DEFAULT);
        visits.enter("old", 7, "주민");
        room.tick(1000);
        room.move("old", 1, 0, 1000);
        AvatarPosition last = position(room.tick(1100).players().get(0));
        doThrow(new TransientDataAccessResourceException("temporary")).doNothing().when(avatars).savePosition(7, last);

        visits.leave("old");
        RooftopRoom.Pose rejoined = visits.enter("new", 7, "주민").state().players().get(0);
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
        CountDownLatch left = new CountDownLatch(1);
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        RooftopRoom room = new RooftopRoom(mock(RooftopJournal.class)) {
            @Override synchronized Long leave(String connection) {
                Long member = super.leave(connection);
                left.countDown();
                return member;
            }
        };
        AtomicReference<AvatarProfile> stored = new AtomicReference<>(AvatarProfile.DEFAULT);
        AvatarService avatars = mock(AvatarService.class);
        when(avatars.load(7L)).thenAnswer(call -> stored.get());
        doAnswer(call -> {
            writing.countDown();
            assertThat(resume.await(5, SECONDS)).isTrue();
            stored.set(new AvatarProfile(AvatarLook.DEFAULT, null, call.getArgument(1)));
            return null;
        }).when(avatars).savePosition(eq(7L), any());
        RooftopVisits visits = new RooftopVisits(room, avatars);
        visits.enter("old", 7, "주민");
        room.tick(1000);
        room.move("old", 1, 0, 1000);
        AvatarPosition first = position(room.tick(1100).players().get(0));

        ExecutorService workers = Executors.newFixedThreadPool(3);
        try {
            Future<?> checkpoint = workers.submit(visits::checkpoint);
            assertThat(writing.await(5, SECONDS)).isTrue();
            AvatarPosition last = position(room.tick(1200).players().get(0));
            assertThat(last).isNotEqualTo(first);
            Future<?> departure = workers.submit(() -> visits.leave("old"));
            assertThat(left.await(5, SECONDS)).isTrue();
            Future<RooftopRoom.Admission> refresh = workers.submit(() -> visits.enter("new", 7, "주민"));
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
