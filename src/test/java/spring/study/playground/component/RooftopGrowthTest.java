package spring.study.playground.component;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.organizer.CalendarService;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.service.AvatarService;
import spring.study.playground.entity.BattleElement;
import spring.study.playground.entity.RoofRecord;
import spring.study.common.time.ServiceTime;
import spring.study.studio.Marks;
import spring.study.studio.roof.Raid;
import spring.study.studio.roof.RoofActions;
import spring.study.studio.work.WorkspaceService;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({RooftopGrowth.class, RooftopRoom.class, AvatarService.class, RooftopJournal.class,
        RooftopSeason.class, Marks.class, RoofActions.class, Raid.class, WorkspaceService.class, CalendarService.class})
class RooftopGrowthTest {
    @org.junit.jupiter.api.io.TempDir static java.nio.file.Path journal;

    @org.springframework.test.context.DynamicPropertySource
    static void journalLocation(org.springframework.test.context.DynamicPropertyRegistry properties) {
        properties.add("study.rooftop.journal", journal::toString);
    }

    @Autowired RooftopGrowth growth;
    @Autowired RooftopRoom room;
    @Autowired AvatarService avatars;
    @Autowired EntityManager em;
    @Autowired RooftopSeason season;
    @Autowired RoofActions club;

    private long join(String name, String phone) {
        var member = Member.builder().email(name + "@example.test").pwd("unused").name(name)
                .role(Role.USER).phone(phone).birth("2000-01-01").profile("default.png").build();
        em.persist(member);
        long id = member.getId();
        room.enter(name, id, name, avatars.load(id));
        return id;
    }

    @Test
    void bothSidesAreRecordedOnceOnDisconnectAndRewardsCanBeStored() {
        long first = join("first", "01090000001");
        long second = join("second", "01090000002");
        assertThat(growth.progress(first).xp()).isEqualTo(10);
        assertThat(growth.progress(first).xp()).isEqualTo(10);
        var reward = new AvatarLook(1, 0, 0, 0, 0, 0, 4);
        assertThatThrownBy(() -> growth.checkReward(first, reward)).isInstanceOf(IllegalArgumentException.class);
        room.startBattle("first", room.onlineId(second), 100);
        assertThat(room.matches(first)).isEmpty();
        String id = room.battleUpdates(100).get(0).view().id();
        room.battleAction("second", id, "accept", 0, "", 200);
        room.battleAction("first", id, "move", 1, "PULSE", 300);
        assertThat(room.matches(first)).singleElement().satisfies(view -> {
            assertThat(view.resolved()).isZero();
            assertThat(view.left().last()).isNull();
            assertThat(view.right().last()).isNull();
        });
        assertThat(season.watch(-1)).isEmpty();
        room.battleAction("second", id, "move", 1, "PULSE", 301);
        assertThat(room.matches(second)).singleElement().satisfies(view -> {
            assertThat(view.resolved()).isOne();
            assertThat(view.left().last()).isEqualTo(BattleMove.PULSE);
        });
        room.leave("second");
        // Restart before the next broadcast or worker tick. Both outcomes must be recoverable.
        var restored = new RooftopRoom(new RooftopJournal(journal));
        assertThat(restored.pendingResults()).hasSize(1);
        var sides = restored.pendingResults().get(0);
        assertThat(sides).hasSize(2);
        growth.record(sides);
        em.flush();
        em.clear();
        // Simulate another stop after commit and before the file was acknowledged.
        growth.record(new RooftopJournal(journal).recover().get(0));
        room.recorded(id);
        room.battleUpdates(400);
        assertThat(new RooftopJournal(journal).recover()).isEmpty();
        assertThat(room.pendingResults()).isEmpty();
        em.flush();
        em.clear();
        var progress = growth.progress(first);
        assertThat(progress.battles()).hasSize(1);
        assertThat(progress.battles().get(0).online()).isNull();
        assertThat(progress.xp()).isEqualTo(55);
        assertThat(progress.daily()).isTrue();
        assertThat(progress.level()).isEqualTo(2);
        assertThat(progress.weekly().get(0).wins()).isOne();
        assertThat(progress.mastery().get(0).wins()).isOne();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(progress);
        assertThat(json.path("weekly").get(0).path("wins").asInt()).isOne();
        assertThat(json.path("battles").get(0).path("turns").asInt()).isOne();
        assertThat(json.toString()).doesNotContain("memberId", "opponentId", "email", "eventKey");
        var loser = growth.progress(second);
        assertThat(loser.xp()).isEqualTo(40);
        assertThat(loser.battles().get(0).online()).isEqualTo(room.onlineId(first));
        growth.savePreset(first, 1, reward);
        em.flush();
        em.clear();
        assertThat(growth.progress(first).presets().get(1).accessories()).containsExactly(4);
        assertThat(growth.progress(second).presets()).isEmpty();
        room.leave("first");
    }

    @Test
    void practiceHasASeparateHistoryAndNoRanking() {
        long id = join("practice", "01090000003");
        room.startBattle("practice", null, 100);
        assertThat(season.watch(id)).isEmpty();
        String key = room.battleUpdates(100).get(0).view().id();
        room.battleAction("practice", key, "move", 1, "PULSE", 200);
        room.battleAction("practice", key, "forfeit", 0, "", 300);
        assertThat(new RooftopJournal(journal).recover()).hasSize(1);
        room.battleUpdates(301);
        growth.record(room.pendingResults().get(0));
        room.recorded(key);
        var progress = growth.progress(id);
        assertThat(progress.practice()).hasSize(1);
        assertThat(progress.weekly()).isEmpty();
        assertThat(progress.battles()).isEmpty();
        room.leave("practice");
    }

    @Test
    void previousSeasonUnlocksOneCrownWithoutAddingFakeBattles() {
        long id = join("champ", "01090000011");
        var member = em.find(Member.class, id);
        var crown = new AvatarLook(1, 0, 0, 0, 0, 0, 5);
        assertThatThrownBy(() -> growth.checkReward(id, crown)).isInstanceOf(IllegalArgumentException.class);
        var start = YearMonth.from(ServiceTime.today()).atDay(1).atStartOfDay();
        var win = new RoofRecord("deciding", member, start.minusSeconds(1), "win", 20);
        win.match(3, false, null, "상대", BattleElement.AIR, BattleElement.FIRE);
        em.persist(win);
        var practice = new RoofRecord("training", member, start, "win", 20);
        practice.match(3, true, null, "연습", BattleElement.AIR, BattleElement.FIRE);
        em.persist(practice);
        season.award();
        season.award();
        em.flush();
        var table = season.table(id);
        assertThat(table.winners()).singleElement().satisfies(rank -> {
            assertThat(rank.mine()).isTrue();
            assertThat(rank.wins()).isOne();
        });
        assertThat(table.leaders()).isEmpty();
        assertThat(table.crown()).isTrue();
        growth.checkReward(id, crown);
        growth.savePreset(id, 2, crown);
        assertThat(growth.progress(id).battles()).hasSize(1);
        assertThat(growth.progress(id).presets().get(2).accessories()).containsExactly(5);
        assertThat(em.createQuery("select count(r) from RoofRecord r where r.result='season'", Long.class)
                .getSingleResult()).isOne();
        room.leave("champ");
    }

    @Test
    void attendanceCanOnlyBeClaimedOnceAndGardenFurnitureIsFree() {
        long id = join("regular", "01090000012");
        var member = em.find(Member.class, id);
        growth.progress(id);
        for (int n = 1; n <= 6; n++)
            em.persist(new RoofRecord("visit-" + n, member, ServiceTime.now().minusDays(n), "visit", 10));
        var claim = new RoofActions.Change("claim", 3, 0, "");
        var place = new RoofActions.Change("place", 4, 0, "");
        assertThat(club.profile(member).titles()).contains("옥상 단골").doesNotContain("옥상 지킴이");
        club.change(member, claim);
        assertThat(club.profile(member).coins()).isEqualTo(5);
        assertThatThrownBy(() -> club.change(member, claim)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(club.profile(member).shop().subList(4, 8))
                .allSatisfy(item -> {
                    assertThat(item.owned()).isTrue();
                    assertThat(item.cost()).isZero();
                });
        assertThatThrownBy(() -> club.change(member, new RoofActions.Change("buy", 4, 0, "")))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        club.change(member, place);
        assertThat(club.profile(member).tiles()).startsWith("4");
        assertThatThrownBy(() -> club.change(member, new RoofActions.Change("place", 3, 0, "")))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(club.profile(member).coins()).isEqualTo(5);
        room.leave("regular");
    }
}
