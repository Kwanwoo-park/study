package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.BattleElement;

import static org.assertj.core.api.Assertions.*;
import static spring.study.playground.entity.BattleElement.*;

class BattleElementTest {
    private RooftopBattle battle;
    private String id;

    private void start(BattleElement a, BattleElement b) {
        RooftopBattle.Avatar host = new RooftopBattle.Avatar("a", "하늘", AvatarLook.DEFAULT, a);
        RooftopBattle.Avatar guest = new RooftopBattle.Avatar("b", "바다", AvatarLook.DEFAULT, b);
        battle = new RooftopBattle(host, guest, 0);
        id = battle.view("b", 0).id();
        battle.act("b", id, "accept", 0, "", 1);
    }

    private RooftopBattle.View turn(String a, String b) {
        int turn = battle.view("a", 10).turn();
        battle.act("a", id, "move", turn, a, 10);
        battle.act("b", id, "move", turn, b, 10);
        return battle.view("a", 10);
    }

    @Test
    void eachSkillHasTwoAdvantagesTwoWeaknessesAndTwoNeutralMatches() {
        assertThat(BattleMove.SKILLS).hasSize(6);
        assertThat(BattleMove.SKILLS.values()).extracting(BattleMove.Skill::move).doesNotHaveDuplicates();
        for (BattleElement a : values()) {
            BattleMove.Skill skill = BattleMove.SKILLS.get(a);
            assertThat(skill.move().element).isEqualTo(a);
            assertThat(skill.vs().values()).extracting(BattleMove.Power::percent)
                    .containsExactlyInAnyOrder(80, 80, 100, 100, 120, 120);
            for (BattleElement b : values()) {
                assertThat(a.powerAgainst(b) + b.powerAgainst(a)).isEqualTo(200);
                start(a, b);
                RooftopBattle.View result = turn(skill.move().name(), "PULSE");
                assertThat(result.me().damage()).isEqualTo(20);
                assertThat(result.rival().damage()).isEqualTo(skill.vs().get(b).damage());
            }
        }
    }

    @Test
    void wrongSkillRejectedWithoutConsumingTurnAndNoConsecutiveUse() {
        start(WATER, EARTH);
        for (BattleMove.Skill skill : BattleMove.SKILLS.values()) {
            if (skill.move() == BattleMove.TIDE) continue;
            assertThatThrownBy(() -> turn(skill.move().name(), "PULSE")).hasMessageContaining("내 속성");
        }
        turn("PULSE", "PULSE");
        RooftopBattle.View wave = turn("TIDE", "PULSE");
        assertThat(wave.me().restored()).isEqualTo(12);
        assertThat(wave.me().stars()).isOne();
        assertThat(wave.rival().damage()).isEqualTo(22);
        assertThatThrownBy(() -> turn("TIDE", "PULSE")).hasMessageContaining("연속");
        turn("PULSE", "PULSE");
        RooftopBattle.View blocked = turn("TIDE", "SHIELD");
        assertThat(blocked.me().restored()).isZero();
        assertThat(blocked.me().damage()).isEqualTo(12);
        assertThat(blocked.rival().damage()).isZero();
    }

    @Test
    void quakeBreaksShieldAndGustRewardsPredictingStarMoves() {
        start(EARTH, FIRE);
        RooftopBattle.View quake = turn("QUAKE", "SHIELD");
        assertThat(quake.rival().damage()).isEqualTo(38);
        assertThat(quake.me().damage()).isZero();
        start(AIR, GRASS);
        assertThat(turn("GUST", "ROOT").rival().damage()).isEqualTo(43);
        start(AIR, WATER);
        turn("PULSE", "PULSE");
        turn("PULSE", "PULSE");
        RooftopBattle.View gust = turn("GUST", "METEOR");
        assertThat(gust.rival().damage()).isEqualTo(36);
        assertThat(gust.me().damage()).isEqualTo(44);
    }

    @Test
    void electricityDrainsOnlyAvailableStarsAfterSpendingAndRespectsShield() {
        start(ELECTRIC, WATER);
        RooftopBattle.View hit = turn("VOLT", "PULSE");
        assertThat(hit.rival().stars()).isOne();
        assertThat(hit.rival().lostStars()).isOne();
        turn("PULSE", "PULSE");
        assertThat(turn("VOLT", "SHIELD").rival().stars()).isEqualTo(3);
        start(WATER, ELECTRIC);
        RooftopBattle.View both = turn("TIDE", "VOLT");
        assertThat(both.me().stars()).isZero();
        assertThat(both.me().lostStars()).isZero();
        assertThat(both.rival().damage()).isEqualTo(14);
    }

    @Test
    void vinesBlockRecoveryInEitherOrderForOneTurnOnly() {
        start(GRASS, WATER);
        turn("PULSE", "PULSE");
        RooftopBattle.View vines = turn("ROOT", "BLOOM");
        assertThat(vines.rival().healBlocked()).isTrue();
        assertThat(vines.rival().restored()).isZero();
        assertThat(vines.rival().heals()).isOne();
        assertThat(turn("PULSE", "BLOOM").rival().restored()).isEqualTo(30);
        start(WATER, GRASS);
        turn("PULSE", "PULSE");
        RooftopBattle.View tide = turn("TIDE", "ROOT");
        assertThat(tide.me().healBlocked()).isTrue();
        assertThat(tide.me().restored()).isZero();
        assertThat(tide.rival().damage()).isEqualTo(14);
    }

    @ParameterizedTest
    @CsvSource({"GRASS, 12", "WATER, 8"})
    void fireUsesTheSameMatchupForAllThreeTicks(BattleElement rival, int tick) {
        start(FIRE, rival);
        assertThat(turn("FLAME", "PULSE").rival().burnDamage()).isEqualTo(tick);
        assertThat(turn("PULSE", "SHIELD").rival().burnDamage()).isEqualTo(tick);
        assertThat(turn("PULSE", "PULSE").rival().burnDamage()).isEqualTo(tick);
        assertThat(turn("SHIELD", "PULSE").rival().burnDamage()).isZero();
    }
}
