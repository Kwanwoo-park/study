package spring.study.playground;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.service.AvatarService;

import static org.assertj.core.api.Assertions.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import(AvatarService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AvatarPersistenceTest {
    @Autowired AvatarService avatars;
    @Autowired MemberRepository members;

    @Test
    void lookSurvivesSeparateTransactionsAndBelongsOnlyToItsOwner() {
        long first = member("first"), second = member("second");
        assertThat(avatars.load(first)).isEqualTo(AvatarLook.DEFAULT);
        var changed = new AvatarLook(3, 2, 4, 4, 1, 3, 2);
        avatars.save(first, changed);
        assertThat(avatars.load(second)).isEqualTo(AvatarLook.DEFAULT);
        assertThat(avatars.load(first)).isEqualTo(changed);
        avatars.save(first, AvatarLook.DEFAULT);
        assertThat(avatars.load(first)).isEqualTo(AvatarLook.DEFAULT);
        avatars.save(first, changed);
        members.deleteById(first);
        assertThat(avatars.load(first)).isEqualTo(AvatarLook.DEFAULT);
        assertThatThrownBy(() -> new AvatarLook(0, 0, 0, 5, 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    private long member(String name) {
        return members.save(Member.builder().name(name).role(Role.USER).email(name + "@example.test").pwd("test")
                .phone(name).birth("2000-01-01").profile("test.png").build()).getId();
    }
}
