package spring.study.favorite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.H2JpaTest;
import spring.study.board.component.BoardPurchases;
import spring.study.board.entity.Board;
import spring.study.board.service.BoardService;
import spring.study.common.config.JacksonConfig;
import spring.study.common.dto.Reactions;
import spring.study.common.entity.CommonVisibility;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.favorite.component.BoardReactions;
import spring.study.favorite.entity.Favorite;
import spring.study.favorite.facade.FavoriteApiFacade;
import spring.study.favorite.service.FavoriteService;
import spring.study.follow.entity.Follow;
import spring.study.follow.facade.FollowApiFacade;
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

@H2JpaTest
@Import({MemberService.class, BoardService.class, BoardPurchases.class, FavoriteService.class, FollowService.class, BoardReactions.class, FavoriteApiFacade.class, FollowApiFacade.class, VisibilityAccessPolicy.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RelationshipConcurrencyTest {
    @Autowired MemberRepository members;
    @Autowired BoardService boards;
    @Autowired FavoriteApiFacade likes;
    @Autowired BoardReactions reactions;
    @Autowired FavoriteService favorites;
    @Autowired FollowApiFacade follows;
    @Autowired FollowService links;
    @MockitoBean NotificationService notifications;

    @Test
    void followingFlagsMatchOnlyVisiblePageRowsInBothDirectionsAndLikes() {
        Member viewer = member("viewer", "01012340101");
        Member author = member("writer", "01012340102");
        Member friend = member("friend", "01012340103");
        Member stranger = member("stranger", "01012340104");
        Member hidden = member("hidden", "01012340105");
        hidden.changeVisibility(CommonVisibility.PRIVATE);
        members.saveAndFlush(hidden);
        links.save(viewer, friend);
        Follow incoming = links.save(friend, author);
        Follow outgoing = links.save(author, friend);
        Follow other = links.save(stranger, author);
        links.save(hidden, author);

        Map<?, ?> followers = (Map<?, ?>) follows.getFollower(author.getEmail(), viewer, 0, 10).getBody();
        assertThat(followers.get("follow")).isEqualTo(Map.of(incoming.getId(), true, other.getId(), false));
        assertThat(followers.get("totalCount")).isEqualTo(2L);
        Map<?, ?> following = (Map<?, ?>) follows.getFollowing(author.getEmail(), viewer, 0, 10).getBody();
        assertThat(following.get("follow")).isEqualTo(Map.of(outgoing.getId(), true));

        Board board = boards.save(Board.builder().member(author).content("post").build());
        Favorite first = favorites.save(friend, board);
        Favorite second = favorites.save(stranger, board);
        Map<?, ?> latest = (Map<?, ?>) likes.getList(board.getId(), viewer, 0, 1).getBody();
        assertThat(latest.get("following")).isEqualTo(Map.of(second.getId(), false));
        assertThat(latest.get("nextCursor")).isEqualTo(2);
        Map<?, ?> earlier = (Map<?, ?>) likes.getList(board.getId(), viewer, 1, 1).getBody();
        assertThat(earlier.get("following")).isEqualTo(Map.of(first.getId(), true));
        assertThat(earlier.get("nextCursor")).isEqualTo(0);
    }

    @Test
    void favoriteListSerializesSeveralReactionsIncludingTheAuthorAndViewer() throws Exception {
        Member author = member("post-owner", "test-owner");
        Member viewer = member("post-viewer", "test-viewer");
        Member friend = member("post-friend", "test-friend");
        Board board = boards.save(Board.builder().member(author).content("post").build());
        links.save(viewer, friend);
        Favorite first = favorites.save(author, board);
        Favorite second = favorites.save(viewer, board);
        Favorite third = favorites.save(friend, board, "👍");

        ObjectMapper mapper = new JacksonConfig().objectMapper();
        Object body = likes.getList(board.getId(), viewer, 0, 10).getBody();
        JsonNode json = mapper.readTree(mapper.writeValueAsBytes(body));
        assertThat(json.path("totalCount").asInt()).isEqualTo(3);
        assertThat(json.path("nextCursor").asInt()).isZero();
        JsonNode list = json.path("list");
        assertThat(list.size()).isEqualTo(3);
        assertThat(list.get(0).path("member").path("email").asText()).isEqualTo(friend.getEmail());
        assertThat(list.get(0).path("emoji").asText()).isEqualTo("👍");
        assertThat(list.get(1).path("member").path("email").asText()).isEqualTo(viewer.getEmail());
        assertThat(list.get(2).path("member").path("email").asText()).isEqualTo(author.getEmail());
        for (JsonNode row : list) {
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
        MemberRequestDto request = MemberRequestDto.builder().email(author.getEmail()).build();
        when(notifications.createNotification(any(), anyString(), eq(Group.FAVORITE), anyString())).thenReturn(mock(Notification.class));
        when(notifications.createNotification(any(), anyString(), eq(Group.FOLLOW))).thenReturn(mock(Notification.class));

        twice(() -> likes.like(post.getId(), reader));
        assertThat(favorites.countFavorites(post)).isOne();
        List<Long> ids = List.of(post.getId(), -1L);
        FavoriteService.Summary summary = favorites.summarize(reader, ids);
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
        Long original = favorites.findByMemberAndBoard(reader, post).getId();
        twice(() -> ResponseEntity.ok(reactions.set(reader, id, "👏")));
        assertThat(reactions.read(reader, id).counts()).isEqualTo(Map.of("👏", 1L));
        assertThat(favorites.findByMemberAndBoard(reader, post).getId()).isEqualTo(original);
        assertThat(favorites.summarize(reader, List.of(id)).mine()).containsEntry(id, "👏");
        Reactions own = reactions.set(author, id, "😂").reactions();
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
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier ready = new CyclicBarrier(2);
        Callable<ResponseEntity<?>> simultaneous = () -> {
            ready.await(5, TimeUnit.SECONDS);
            return action.call();
        };
        try {
            Future<ResponseEntity<?>> first = pool.submit(simultaneous);
            Future<ResponseEntity<?>> second = pool.submit(simultaneous);
            assertThat(first.get(10, TimeUnit.SECONDS).getStatusCode().is2xxSuccessful()).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS).getStatusCode().is2xxSuccessful()).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }
}
