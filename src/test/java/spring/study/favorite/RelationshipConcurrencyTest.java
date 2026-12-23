package spring.study.favorite;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.component.BoardPurchases;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.common.config.JacksonConfig;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.component.BoardReactions;
import spring.study.favorite.facade.FavoriteFacade;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.facade.FollowFacade;
import spring.study.follow.service.FollowService;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.service.NotificationService;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({MemberService.class, BoardService.class, BoardPurchases.class, FavoriteService.class, FollowService.class, BoardReactions.class, FavoriteFacade.class, FollowFacade.class, VisibilityAccessPolicy.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RelationshipConcurrencyTest {
    @Autowired MemberRepository members;
    @Autowired BoardService boards;
    @Autowired FavoriteFacade likes;
    @Autowired BoardReactions reactions;
    @Autowired FavoriteService favorites;
    @Autowired FollowFacade follows;
    @Autowired FollowService links;
    @MockitoBean NotificationService notifications;

    @Test
    void followingFlagsMatchOnlyVisiblePageRowsInBothDirectionsAndLikes() {
        var viewer = member("viewer", "01012340101");
        var author = member("writer", "01012340102");
        var friend = member("friend", "01012340103");
        var stranger = member("stranger", "01012340104");
        var hidden = member("hidden", "01012340105");
        hidden.changeVisibility(CommonVisibility.PRIVATE);
        members.saveAndFlush(hidden);
        links.save(viewer, friend);
        var incoming = links.save(friend, author);
        var outgoing = links.save(author, friend);
        var other = links.save(stranger, author);
        links.save(hidden, author);

        var followers = (Map<?, ?>) follows.getFollower(author.getEmail(), viewer, 0, 10).getBody();
        assertThat(followers.get("follow")).isEqualTo(Map.of(incoming.getId(), true, other.getId(), false));
        assertThat(followers.get("totalCount")).isEqualTo(2L);
        var following = (Map<?, ?>) follows.getFollowing(author.getEmail(), viewer, 0, 10).getBody();
        assertThat(following.get("follow")).isEqualTo(Map.of(outgoing.getId(), true));

        var board = boards.save(Board.builder().member(author).content("post").build());
        var first = favorites.save(friend, board);
        var second = favorites.save(stranger, board);
        var latest = (Map<?, ?>) likes.getList(board.getId(), viewer, 0, 1).getBody();
        assertThat(latest.get("following")).isEqualTo(Map.of(second.getId(), false));
        assertThat(latest.get("nextCursor")).isEqualTo(2);
        var earlier = (Map<?, ?>) likes.getList(board.getId(), viewer, 1, 1).getBody();
        assertThat(earlier.get("following")).isEqualTo(Map.of(first.getId(), true));
        assertThat(earlier.get("nextCursor")).isEqualTo(0);
    }

    @Test
    void favoriteListSerializesSeveralReactionsIncludingTheAuthorAndViewer() throws Exception {
        var author = member("post-owner", "test-owner");
        var viewer = member("post-viewer", "test-viewer");
        var friend = member("post-friend", "test-friend");
        var board = boards.save(Board.builder().member(author).content("post").build());
        links.save(viewer, friend);
        var first = favorites.save(author, board);
        var second = favorites.save(viewer, board);
        var third = favorites.save(friend, board, "👍");

        var mapper = new JacksonConfig().objectMapper();
        var body = likes.getList(board.getId(), viewer, 0, 10).getBody();
        var json = mapper.readTree(mapper.writeValueAsBytes(body));
        assertThat(json.path("totalCount").asInt()).isEqualTo(3);
        assertThat(json.path("nextCursor").asInt()).isZero();
        var list = json.path("list");
        assertThat(list.size()).isEqualTo(3);
        assertThat(list.get(0).path("member").path("email").asText()).isEqualTo(friend.getEmail());
        assertThat(list.get(0).path("emoji").asText()).isEqualTo("👍");
        assertThat(list.get(1).path("member").path("email").asText()).isEqualTo(viewer.getEmail());
        assertThat(list.get(2).path("member").path("email").asText()).isEqualTo(author.getEmail());
        for (var row : list) {
            assertThat(row.path("board").path("id").asLong()).isEqualTo(board.getId());
            assertThat(row.path("board").has("content")).isFalse();
            assertThat(row.path("member").has("phone")).isFalse();
            assertThat(row.path("member").has("birth")).isFalse();
        }
        assertThat(json.path("following").get(third.getId().toString()).asBoolean()).isTrue();
        assertThat(json.path("following").get(second.getId().toString()).asBoolean()).isFalse();
        assertThat(json.path("following").get(first.getId().toString()).asBoolean()).isFalse();
    }

    @Test
    void repeatedConcurrentChangesCreateOneRowAndOneNotificationPerTransition() throws Exception {
        Member reader = member("reader", "01012340001");
        Member author = member("author", "01012340002");
        Board post = boards.save(Board.builder().member(author).content("post").build());
        var request = MemberRequestDto.builder().email(author.getEmail()).build();
        when(notifications.createNotification(any(), anyString(), eq(Group.FAVORITE), anyString())).thenReturn(mock(Notification.class));
        when(notifications.createNotification(any(), anyString(), eq(Group.FOLLOW))).thenReturn(mock(Notification.class));

        twice(() -> likes.like(post.getId(), reader));
        assertThat(favorites.countFavorites(post)).isOne();
        var ids = List.of(post.getId(), -1L);
        var summary = favorites.summarize(reader, ids);
        assertThat(summary.counts()).containsEntry(post.getId(), 1L).containsEntry(-1L, 0L);
        assertThat(summary.liked()).containsEntry(post.getId(), true).containsEntry(-1L, false);
        assertThat(favorites.summarize(author, ids).liked()).containsEntry(post.getId(), false);
        twice(() -> follows.follow(request, reader));
        assertThat(links.existFollow(reader, author)).isTrue();
        verify(notifications).createNotification(any(), anyString(), eq(Group.FAVORITE), anyString());
        verify(notifications).createNotification(any(), anyString(), eq(Group.FOLLOW));
        twice(() -> likes.unlike(post.getId(), reader));
        twice(() -> follows.unfollow(request, reader));
        assertThat(favorites.countFavorites(post)).isZero();
        assertThat(links.existFollow(reader, author)).isFalse();
    }

    @Test
    void emojiAndHeartUseTheSameRowAndDoNotRepeatNotifications() throws Exception {
        Member reader = member("emoji", "01012340201");
        Member author = member("artist", "01012340202");
        Board post = boards.save(Board.builder().member(author).content("post").build());
        long id = post.getId();
        when(notifications.createNotification(any(), anyString(), eq(Group.FAVORITE), anyString()))
                .thenReturn(mock(Notification.class));

        likes.like(id, reader);
        assertThat(reactions.read(reader, id).mine()).isEqualTo("❤️");
        var original = favorites.findByMemberAndBoard(reader, post).getId();
        twice(() -> ResponseEntity.ok(reactions.set(reader, id, "👏")));
        assertThat(reactions.read(reader, id).counts()).isEqualTo(Map.of("👏", 1L));
        assertThat(favorites.findByMemberAndBoard(reader, post).getId()).isEqualTo(original);
        assertThat(favorites.summarize(reader, List.of(id)).mine()).containsEntry(id, "👏");
        var own = reactions.set(author, id, "😂").reactions();
        assertThat(own.counts()).isEqualTo(Map.of("👏", 1L, "😂", 1L));
        assertThat(favorites.summarize(reader, List.of(id)).counts()).containsEntry(id, 2L);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reactions.set(reader, id, "invalid"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        likes.unlike(id, reader);
        assertThat(reactions.read(reader, id).mine()).isNull();
        assertThat(reactions.set(author, id, "").reactions().total()).isZero();
        verify(notifications, times(1)).createNotification(any(), anyString(), eq(Group.FAVORITE), anyString());
    }

    private Member member(String name, String phone) {
        return members.saveAndFlush(Member.builder().name(name).phone(phone).email(name + "@example.test")
                .pwd("unused").role(Role.USER).birth("2000-01-01").profile("profile.png").build());
    }

    private void twice(Callable<ResponseEntity<?>> action) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CyclicBarrier(2);
        Callable<ResponseEntity<?>> simultaneous = () -> {
            ready.await(5, TimeUnit.SECONDS);
            return action.call();
        };
        try {
            var first = pool.submit(simultaneous);
            var second = pool.submit(simultaneous);
            assertThat(first.get(10, TimeUnit.SECONDS).getStatusCode().is2xxSuccessful()).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS).getStatusCode().is2xxSuccessful()).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }
}
