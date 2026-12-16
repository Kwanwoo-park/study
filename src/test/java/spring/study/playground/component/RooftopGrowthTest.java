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
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.service.AvatarService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({RooftopGrowth.class, RooftopRoom.class, AvatarService.class, RooftopJournal.class})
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
        String id = room.battleUpdates(100).get(0).view().id();
        room.battleAction("second", id, "accept", 0, "", 200);
        room.battleAction("first", id, "move", 1, "PULSE", 300);
        room.battleAction("second", id, "move", 1, "PULSE", 301);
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
}
