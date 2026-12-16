package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RooftopResultWriterTest {
    @Test
    void unrelatedMatchesContinueAndTheSamePlayersRetryInOrder() {
        var room = mock(RooftopRoom.class);
        var growth = mock(RooftopGrowth.class);
        var writer = new RooftopResultWriter(room, growth);
        var failed = match("bad", 1);
        var later = match("later", 1);
        var other = match("other", 2);
        when(room.pendingCount()).thenReturn(3, 2, 2);
        when(room.pendingResults()).thenReturn(List.of(failed, later, other)).thenReturn(List.of(failed, later));
        doThrow(new IllegalStateException("DB retry")).doNothing().when(growth).record(failed);

        assertThat(writer.flush(0)).containsExactly(2L);
        assertThat(writer.flush(1999)).isEmpty();
        verify(room).pendingResults();
        verify(growth, never()).record(later);
        verify(room, never()).recorded("bad");
        assertThat(writer.flush(2000)).containsExactly(1L);
        var recorded = inOrder(room);
        recorded.verify(room).recorded("other");
        recorded.verify(room).recorded("bad");
        recorded.verify(room).recorded("later");
    }

    private List<RooftopRoom.Outcome> match(String id, long player) {
        return List.of(new RooftopRoom.Outcome(id, player, null, 1, 1, "win", true, "test", null, null));
    }
}
