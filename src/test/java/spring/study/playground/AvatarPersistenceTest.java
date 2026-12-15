package spring.study.playground;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.forbidden.entity.Forbidden;
import spring.study.forbidden.entity.Risk;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.playground.component.AvatarNamePolicy;
import spring.study.playground.entity.AvatarColors;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarPosition;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.repository.PlaygroundAvatarRepository;
import spring.study.playground.facade.AvatarFacade;
import spring.study.playground.service.AvatarService;

import static org.assertj.core.api.Assertions.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({AvatarFacade.class, AvatarService.class, AvatarNamePolicy.class, ForbiddenService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AvatarPersistenceTest {
    @Autowired AvatarService avatars;
    @Autowired PlaygroundAvatarRepository profiles;
    @Autowired JdbcTemplate jdbc;
    @Autowired AvatarFacade wardrobe;
    @Autowired MemberRepository members;
    @Autowired ForbiddenService forbidden;

    @Test
    void lookSurvivesSeparateTransactionsAndBelongsOnlyToItsOwner() {
        long first = member("first"), second = member("second");
        var element = avatars.load(first).element();
        assertThat(element).isNotNull();
        assertThat(avatars.load(first)).isEqualTo(new AvatarProfile(AvatarLook.DEFAULT, null, null, element));
        var changed = new AvatarLook(3, 2, 4, 4, 1, 3, 2);
        wardrobe.save(first, changed, null);
        assertThat(avatars.load(first)).isEqualTo(new AvatarProfile(changed, null, null, element));
        wardrobe.save(first, changed, "  새벽별  ");
        assertThat(avatars.load(second).look()).isEqualTo(AvatarLook.DEFAULT);
        assertThat(avatars.load(first)).isEqualTo(new AvatarProfile(changed, "새벽별", null, element));
        assertThat(members.findById(first).orElseThrow().getName()).isEqualTo("first");
        wardrobe.save(first, AvatarLook.DEFAULT, null);
        assertThat(avatars.load(first)).isEqualTo(new AvatarProfile(AvatarLook.DEFAULT, "새벽별", null, element));
        wardrobe.save(first, changed, "  ");
        assertThat(avatars.load(first)).isEqualTo(new AvatarProfile(changed, null, null, element));
        members.deleteById(first);
        assertThat(profiles.existsById(first)).isFalse();
        assertThatThrownBy(() -> new AvatarLook(0, 0, 0, 5, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void customColorsSurviveReloadAndLegacyEditsUntilExplicitlyReset() {
        long id = member("palette");
        var colors = new AvatarColors(0, 0x010203, 0xffffff, 0x0066cc, 0xd2a3b4);
        var look = new AvatarLook(2, 3, 1, 4, 3, 1, 1, 5, colors);
        wardrobe.save(id, look, null);
        assertThat(avatars.load(id).look()).isEqualTo(look);
        wardrobe.save(id, new AvatarLook(2, 3, 1, 4, 3, 1, 1), "새 이름");
        assertThat(avatars.load(id).look()).isEqualTo(look);

        var partial = new AvatarColors(null, 0, null, null, null);
        wardrobe.save(id, new AvatarLook(2, 3, 1, 4, 3, 1, 1, 5, partial), null);
        assertThat(avatars.load(id).look().colors()).isEqualTo(partial);
        var reset = new AvatarColors(null, null, null, null, null);
        wardrobe.save(id, new AvatarLook(2, 3, 1, 4, 3, 1, 1, 5, reset), null);
        assertThat(avatars.load(id).look()).isEqualTo(new AvatarLook(2, 3, 1, 4, 3, 1, 1, 5));
    }

    @Test
    void firstVisitAssignsLegacyAvatarsOnceWithoutChangingNameOrPosition() {
        long id = member("legacy");
        var position = new AvatarPosition(1.0, 2.0, .5);
        wardrobe.save(id, AvatarLook.DEFAULT, "별사탕");
        avatars.savePosition(id, position);
        jdbc.update("UPDATE playground_avatar SET battle_element = NULL WHERE member_id = ?", id);
        var profile = avatars.load(id);
        assertThat(profile.element()).isNotNull();
        assertThat(profile.characterName()).isEqualTo("별사탕");
        assertThat(profile.position()).isEqualTo(position);
        assertThat(profiles.findById(id).orElseThrow().profile()).isEqualTo(profile);
        assertThat(avatars.load(id)).isEqualTo(profile);
    }

    @Test
    void invalidNamePreservesAvatar() {
        long id = member("stargazer");
        String name = "🌙".repeat(24);
        var saved = wardrobe.save(id, AvatarLook.DEFAULT, name);
        assertThat(avatars.load(id).characterName()).isEqualTo(name);
        forbidden.save(Forbidden.builder().word("금지이름").status(Status.APPROVAL).risk(Risk.LOW).build());
        var otherLook = new AvatarLook(2, 2, 2, 2, 2, 2, 2);
        for (String invalid : new String[]{name + "별", "alias@example.test", "별\n빛", "\u200B", "새금지이름"}) {
            assertThatThrownBy(() -> wardrobe.save(id, otherLook, invalid)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(avatars.load(id)).isEqualTo(saved);
    }

    @Test
    void positionAndWardrobeWritesKeepEachOthersFieldsAndBelongToOneMember() {
        long id = member("walker"), other = member("bystander");
        var first = new AvatarPosition(3.25, 2.75, Math.PI / 2);
        avatars.savePosition(id, first);
        var element = profiles.findById(id).orElseThrow().profile().element();
        assertThat(element).isNotNull();
        assertThat(avatars.load(id)).isEqualTo(new AvatarProfile(AvatarLook.DEFAULT, null, first, element));

        var look = new AvatarLook(2, 1, 0, 4, 1, 2, 1);
        wardrobe.save(id, look, "산책자");
        assertThat(avatars.load(id)).isEqualTo(new AvatarProfile(look, "산책자", first, element));
        var last = new AvatarPosition(-1.25, 3.0, -.5);
        avatars.savePosition(id, last);
        assertThat(avatars.load(id)).isEqualTo(new AvatarProfile(look, "산책자", last, element));
        assertThat(avatars.load(other).position()).isNull();

        members.deleteById(id);
        avatars.savePosition(id, first);
        assertThat(profiles.existsById(id)).isFalse();
    }

    @Test
    void layeredAccessoriesSurvivePositionSavesAndSingleSelectClients() {
        long id = member("dresser"), other = member("neighbor");
        wardrobe.save(id, new AvatarLook(1, 0, 0, 0, 0, 0, 3), "구름");
        assertThat(avatars.load(id).look().accessories()).containsExactly(3);

        wardrobe.save(id, new AvatarLook(1, 0, 0, 0, 0, 0, 1, 7), null);
        var position = new AvatarPosition(1.25, 2.75, -.5);
        avatars.savePosition(id, position);
        var saved = avatars.load(id);
        assertThat(saved.look().accessories()).containsExactly(1, 2, 3);
        assertThat(saved.look().accessory()).isEqualTo(1);
        assertThat(saved.characterName()).isEqualTo("구름");
        assertThat(avatars.load(other).look().accessories()).isEmpty();

        wardrobe.save(id, new AvatarLook(1, 0, 0, 2, 0, 0, 1), null);
        assertThat(avatars.load(id).look().accessories()).containsExactly(1, 2, 3);
        // An old tab copies the previous list but changes its single selector to the backpack.
        wardrobe.save(id, new AvatarLook(1, 0, 0, 2, 0, 0, 3, 7), null);
        assertThat(avatars.load(id).look().accessories()).containsExactly(3);
        // A changed list is authoritative even if a client echoes the old primary accessory.
        wardrobe.save(id, new AvatarLook(1, 0, 0, 2, 0, 0, 3, 5), null);
        assertThat(avatars.load(id).look().accessories()).containsExactly(1, 3);
        wardrobe.save(id, new AvatarLook(1, 0, 0, 2, 0, 0, 1, 1), null);
        assertThat(avatars.load(id).look().accessories()).containsExactly(1);
        wardrobe.save(id, new AvatarLook(1, 0, 0, 2, 0, 0, 0, 0), null);
        saved = avatars.load(id);
        assertThat(saved.look().accessories()).isEmpty();
        assertThat(saved.look().top()).isEqualTo(2);
        assertThat(saved.position()).isEqualTo(position);
    }

    private long member(String name) {
        return members.save(Member.builder().name(name).role(Role.USER).email(name + "@example.test").pwd("test")
                .phone(name).birth("2000-01-01").profile("test.png").build()).getId();
    }
}
