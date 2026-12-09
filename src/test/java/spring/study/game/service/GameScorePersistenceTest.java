package spring.study.game.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.entity.CommonVisibility;
import spring.study.game.dto.GameLeaderboard;
import spring.study.game.entity.MiniGame;
import spring.study.game.facade.GameScoreFacade;
import spring.study.game.repository.GameScoreRepository;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.member.service.MemberService;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({GameScoreFacade.class, GameScoreService.class, WeeklyGameScoreService.class, MemberService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GameScorePersistenceTest {
    @Autowired GameScoreFacade games;
    @Autowired MemberRepository members;
    @Autowired GameScoreRepository scores;

    @Test
    void rankingKeepsOnlyBetterRecordsAndShowsTiesWithoutExposingPrivateNames() {
        Member first = member(1, CommonVisibility.PUBLIC);
        Member second = member(2, CommonVisibility.PRIVATE);
        Member third = member(3, CommonVisibility.PUBLIC);
        games.saveBest("symbols", first, 16);
        games.saveBest("symbols", first, 12);
        games.saveBest("symbols", second, 16);
        games.saveBest("symbols", third, 11);
        games.saveBest("pairs", first, 7500);
        games.saveBest("pairs", first, 6400);
        games.saveBest("pairs", first, 8100);
        games.saveBest("pairs", third, 6200);

        GameLeaderboard symbols = games.leaderboard("symbols", third);
        assertThat(symbols.leaders()).extracting(GameLeaderboard.Entry::rank).containsExactly(1L, 1L, 3L);
        assertThat(symbols.leaders()).extracting(GameLeaderboard.Entry::name).containsExactlyInAnyOrder("회원 1", "비공개 회원", "회원 3");
        assertThat(symbols.personal()).isEqualTo(new GameLeaderboard.PersonalRecord(3, 11));
        GameLeaderboard pairs = games.leaderboard("pairs", first);
        assertThat(pairs.leaders()).extracting(GameLeaderboard.Entry::score).containsExactly(6200, 6400);
        assertThat(pairs.personal()).isEqualTo(new GameLeaderboard.PersonalRecord(2, 6400));
        assertThat(pairs.weekly().leaders()).extracting(GameLeaderboard.Entry::score).containsExactly(6200, 6400);
        assertThat(pairs.weekly().personal()).isEqualTo(pairs.personal());
        assertThat(games.leaderboard("pairs", null).personal()).isNull();
        assertThatThrownBy(() -> games.saveBest("pairs", first, 0)).isInstanceOf(ResponseStatusException.class);

        members.deleteById(third.getId());
        assertThat(scores.findByMemberIdAndGame(third.getId(), MiniGame.PAIRS)).isEmpty();
    }

    @Test
    void simultaneousFirstSubmissionsKeepTheHigherScore() throws Exception {
        Member player = member(4, CommonVisibility.PUBLIC);
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> { start.await(); return games.saveBest("sequence", player, 3); });
            var second = pool.submit(() -> { start.await(); return games.saveBest("sequence", player, 7); });
            start.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertThat(games.leaderboard("sequence", player).personal())
                    .isEqualTo(new GameLeaderboard.PersonalRecord(1, 7));
        } finally {
            pool.shutdownNow();
        }
    }

    private Member member(int index, CommonVisibility visibility) {
        Member member = Member.builder().email("games" + index + "@example.test").name("회원 " + index).pwd("test")
                .phone("0100000000" + index).birth("2000-01-01").profile("profile.png").role(Role.USER).build();
        member.setVisibility(visibility);
        return members.save(member);
    }
}
