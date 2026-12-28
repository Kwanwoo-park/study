package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.BattleElement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RooftopBattleTest {
    private final RooftopRoom room = new RooftopRoom(mock(RooftopJournal.class));
    private final String host = enter("a", 1);
    private final String guest = enter("b", 2);
    private String match;

    private String enter(String connection, long member) {
        AvatarProfile profile = new AvatarProfile(AvatarLook.DEFAULT, null, null, BattleElement.FIRE);
        return room.enter(connection, member, connection, profile).self();
    }

    private RooftopBattle.View update(String connection, long now) {
        return room.battleUpdates(now).stream().filter(u -> u.connection().equals(connection)).findFirst().orElseThrow().view();
    }

    private RooftopBattle.View invite() {
        room.startBattle("a", guest, 100);
        RooftopBattle.View view = update("b", 100);
        match = view.id();
        return view;
    }

    private void accept() {
        invite();
        room.battleAction("b", match, "accept", 0, "", 200);
        assertThat(update("a", 200).turn()).isEqualTo(1);
    }

    private void play(String player, int turn, String move) {
        room.battleAction(player, match, "move", turn, move, 300 + turn);
    }

    private RooftopBattle.View turn(int turn, String first, String second) {
        play("a", turn, first);
        play("b", turn, second);
        return update("a", 300 + turn);
    }

    @Test
    void failedJournalDefersFinalAnnouncementUntilCommit() throws Exception {
        RooftopJournal journal = mock(RooftopJournal.class);
        org.mockito.Mockito.doThrow(new java.io.IOException("unavailable")).when(journal).save(org.mockito.ArgumentMatchers.anyList());
        RooftopRoom arena = new RooftopRoom(journal);
        arena.enter("a", 1, "player", new AvatarProfile(AvatarLook.DEFAULT, null, null, BattleElement.FIRE));
        arena.startBattle("a", null, 100);
        String id = arena.battleUpdates(100).get(0).view().id();
        arena.battleAction("a", id, "forfeit", 0, "", 200);
        assertThat(arena.battleUpdates(200)).isEmpty();
        assertThat(arena.pendingResults()).hasSize(1);
        arena.recorded(id);
        assertThat(arena.battleUpdates(300)).singleElement().satisfies(update ->
                assertThat(update.view().result()).isEqualTo("loss"));
    }

    @Test
    void invitationRequiresConsentAndOnlyReservesThePair() {
        enter("c", 3);
        assertThatThrownBy(() -> room.startBattle("a", host, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> room.startBattle("a", "missing", 0)).isInstanceOf(IllegalArgumentException.class);
        RooftopBattle.View invitation = invite();
        assertThat(invitation.phase()).isEqualTo("incoming");
        assertThat(invitation.rival().avatar().id()).isEqualTo(host);
        assertThatThrownBy(() -> room.battleAction("a", match, "accept", 0, "", 110)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> room.startBattle("c", guest, 110)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> room.battleAction("c", match, "accept", 0, "", 110)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> play("a", 1, "PULSE")).isInstanceOf(IllegalArgumentException.class);
        room.battleAction("b", match, "decline", 0, "", 400);
        assertThat(update("a", 400).result()).isEqualTo("cancelled");
        assertThatThrownBy(() -> room.startBattle("a", guest, 500)).isInstanceOf(IllegalArgumentException.class);
        room.startBattle("a", guest, 11_000);
        String newId = update("a", 11_000).id();
        assertThatThrownBy(() -> room.battleAction("a", match, "cancel", 0, "", 11_100)).isInstanceOf(IllegalArgumentException.class);
        room.battleAction("a", newId, "cancel", 0, "", 11_101);
        assertThat(update("b", 11_101).result()).isEqualTo("cancelled");
        assertThat(room.pendingResults()).isEmpty();
    }

    @Test
    void choicesArePrivateAndLockedUntilBothPlayersAct() {
        accept();
        assertThatThrownBy(() -> play("a", 1, "METEOR")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> play("a", 1, "BLOOM")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> play("a", 1, "INVALID")).isInstanceOf(IllegalArgumentException.class);
        play("a", 1, "PULSE");
        assertThatThrownBy(() -> play("a", 1, "SHIELD")).isInstanceOf(IllegalArgumentException.class);
        RooftopBattle.View waiting = update("b", 301);
        assertThat(waiting.selected()).isNull();
        assertThat(waiting.rival().last()).isNull();
        assertThat(waiting.me().hp()).isEqualTo(100);
        assertThat(room.battleUpdates(302)).isEmpty();
        play("b", 1, "SHIELD");
        RooftopBattle.View result = update("a", 302);
        assertThat(result.me().hp()).isEqualTo(88);
        assertThat(result.rival().hp()).isEqualTo(100);
        assertThat(result.me().stars()).isEqualTo(2);
        assertThatThrownBy(() -> play("a", 1, "PULSE")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> play("b", 2, "SHIELD")).isInstanceOf(IllegalArgumentException.class);
        RooftopBattle.View next = turn(2, "PULSE", "PULSE");
        assertThat(next.me().hp()).isEqualTo(68);
        assertThat(next.rival().hp()).isEqualTo(80);
        RooftopBattle.View third = turn(3, "BLOOM", "METEOR");
        assertThat(third.me().hp()).isEqualTo(54);
        assertThat(third.me().heals()).isEqualTo(1);
        assertThat(third.rival().stars()).isZero();
        RooftopBattle.View fourth = turn(4, "BLOOM", "PULSE");
        assertThat(fourth.me().heals()).isZero();
        assertThatThrownBy(() -> play("a", 5, "BLOOM")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void changingAnOutfitDoesNotChangeThePlayersElement() {
        room.customize("a", new AvatarProfile(AvatarLook.DEFAULT, "새이름", null, BattleElement.WATER));
        RooftopRoom.Pose pose = room.tick(90).players().get(0);
        assertThat(pose.name()).isEqualTo("새이름");
        assertThat(pose.element()).isEqualTo(BattleElement.FIRE);
        accept();
        assertThatThrownBy(() -> play("a", 1, "TIDE")).hasMessageContaining("내 속성");
        assertThat(turn(1, "FLAME", "PULSE").rival().burnDamage()).isEqualTo(10);
    }

    @Test
    void flameTicksExactlyThreeTimesAndDoesNotStack() {
        accept();
        RooftopBattle.View hit = turn(1, "FLAME", "PULSE");
        assertThat(hit.me().stars()).isZero();
        assertThat(hit.rival().hp()).isEqualTo(90);
        assertThat(hit.rival().burnTurns()).isEqualTo(2);
        assertThat(hit.rival().burnDamage()).isEqualTo(10);

        play("b", 2, "SHIELD");
        RooftopBattle.View waiting = update("b", 302);
        assertThat(waiting.me().hp()).isEqualTo(90);
        assertThat(waiting.me().burnTurns()).isEqualTo(2);
        assertThat(room.battleUpdates(303)).isEmpty();
        play("a", 2, "PULSE");
        RooftopBattle.View blocked = update("a", 304);
        assertThat(blocked.rival().hp()).isEqualTo(80);
        assertThat(blocked.rival().burnTurns()).isOne();
        assertThat(blocked.rival().burnDamage()).isEqualTo(10);
        assertThatThrownBy(() -> play("a", 3, "FLAME")).hasMessageContaining("이미 화상");

        RooftopBattle.View last = turn(3, "PULSE", "BLOOM");
        assertThat(last.rival().restored()).isEqualTo(20);
        assertThat(last.rival().damage()).isEqualTo(30);
        assertThat(last.rival().burnDamage()).isEqualTo(10);
        assertThat(last.rival().hp()).isEqualTo(70);
        assertThat(last.rival().burnTurns()).isZero();
        RooftopBattle.View clear = turn(4, "SHIELD", "SHIELD");
        assertThat(clear.rival().hp()).isEqualTo(70);
        assertThat(clear.rival().burnDamage()).isZero();
        assertThat(turn(5, "FLAME", "PULSE").rival().burnTurns()).isEqualTo(2);
    }

    @Test
    void shieldReflectsFlameAndPreventsIgnition() {
        accept();
        RooftopBattle.View blocked = turn(1, "SHIELD", "FLAME");
        assertThat(blocked.me().hp()).isEqualTo(100);
        assertThat(blocked.me().burnTurns()).isZero();
        assertThat(blocked.rival().hp()).isEqualTo(88);
        assertThat(blocked.rival().stars()).isZero();
        assertThatThrownBy(() -> play("b", 2, "FLAME")).hasMessageContaining("별 1개");
        assertThat(turn(2, "PULSE", "PULSE").me().hp()).isEqualTo(80);
    }

    @Test
    void bothPlayersCanBurnAndDamageStopsAtZero() {
        accept();
        RooftopBattle.View first = turn(1, "FLAME", "FLAME");
        assertThat(first.me().burnTurns()).isEqualTo(2);
        assertThat(first.rival().burnTurns()).isEqualTo(2);
        turn(2, "PULSE", "PULSE");
        turn(3, "PULSE", "PULSE");
        turn(4, "FLAME", "FLAME");
        RooftopBattle.View end = turn(5, "PULSE", "PULSE");
        assertThat(end.me().hp()).isZero();
        assertThat(end.rival().hp()).isZero();
        assertThat(end.me().damage()).isEqualTo(20);
        assertThat(end.me().burnDamage()).isZero();
        assertThat(end.result()).isEqualTo("draw");
    }

    @ParameterizedTest
    @CsvSource({"PULSE, 0", "FLAME, 10"})
    void directAndBurnDamageResolveSimultaneousKnockoutsAndReleasePlayers(String move, int finalBurn) {
        accept();
        for (int i = 1; i <= 3; i++) turn(i, "PULSE", "PULSE");
        turn(4, move, "PULSE");
        RooftopBattle.View end = turn(5, "PULSE", "PULSE");
        assertThat(end.result()).isEqualTo("draw");
        assertThat(end.me().hp()).isZero();
        assertThat(end.rival().hp()).isZero();
        assertThat(end.rival().burnDamage()).isEqualTo(finalBurn);
        assertThat(room.tick(400).players()).noneMatch(RooftopRoom.Pose::battling);
        room.startBattle("b", host, 500);
        assertThat(update("a", 500).phase()).isEqualTo("incoming");
    }

    @Test
    void limitsStalematesToTwelveTurns() {
        accept();
        for (int i = 1; i <= 11; i++) {
            String move = i % 2 == 1 ? "SHIELD" : i == 6 ? "BLOOM" : "PULSE";
            turn(i, move, move);
        }
        RooftopBattle.View end = turn(12, "METEOR", "PULSE");
        assertThat(end.result()).isEqualTo("win");
        assertThat(end.turn()).isEqualTo(12);
        assertThat(end.rival().hp()).isPositive();
    }

    @Test
    void deadlineAppliesEvenIfTheNextBroadcastHasNotRun() {
        invite();
        room.battleAction("b", match, "accept", 0, "", 20_100);
        assertThat(update("b", 20_100).result()).isEqualTo("cancelled");
        room.startBattle("b", host, 21_000);
        match = update("a", 21_000).id();
        room.battleAction("a", match, "accept", 0, "", 21_001);
        room.battleAction("a", match, "move", 1, "SHIELD", 21_100);
        assertThat(update("a", 51_001).result()).isEqualTo("win");
    }

    @Test
    void independentMatchesEndOnDisconnectAndForfeit() {
        accept();
        enter("c", 3);
        room.startBattle("c", null, 400);
        RooftopBattle.View practice = update("c", 400);
        assertThat(practice.rival().avatar().name()).isEqualTo("몽실이");
        room.leave("b");
        assertThat(update("a", 401).result()).isEqualTo("win");
        room.battleAction("c", practice.id(), "move", 1, "PULSE", 402);
        assertThat(update("c", 402).resolved()).isEqualTo(1);
        room.battleAction("c", practice.id(), "forfeit", 0, "", 403);
        assertThat(update("c", 403).result()).isEqualTo("loss");
    }
}
