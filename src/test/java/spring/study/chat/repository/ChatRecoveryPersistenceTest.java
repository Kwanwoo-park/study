package spring.study.chat.repository;

import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.dto.ChatPollRequest;
import spring.study.chat.dto.ChatPollResponse;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageHidden;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.ChatPollFacade;
import spring.study.chat.service.ChatPollService;
import spring.study.chat.service.ChatPollVoteService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.component.TransactionRunner;
import spring.study.common.search.KeyboardSearch;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import({ChatPollService.class, ChatPollVoteService.class, ChatRoomService.class, ChatRoomMemberService.class})
class ChatRecoveryPersistenceTest {
    @Test
    void adminRoomsReturnNewestFirstWithParticipantCounts() {
        var older = roomService.createRoom("먼저 만든 방", 3L);
        var newer = roomService.createRoom("나중에 만든 방", 1L);
        assertThat(roomService.adminRooms()).containsExactly(
                new AdminChatRoom(newer.getRoomId(), "나중에 만든 방", 1L),
                new AdminChatRoom(older.getRoomId(), "먼저 만든 방", 3L));
    }

    @Autowired private TestEntityManager em;
    @Autowired private ChatMessageRepository messages;
    @Autowired private ChatRoomRepository rooms;
    @Autowired private ChatRoomService roomService;
    @Autowired private ChatRoomMemberService roomMembers;
    @Autowired private ChatPollService polls;
    @Autowired private ChatPollVoteService votes;
    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    void roomDirectoryBatchesParticipantsAndOnlyCountsVisibleIncomingMessages() {
        Member viewer = chatMember("viewer", "01090100001");
        Member friend = chatMember("friend", "01090100002");
        Member stranger = chatMember("stranger", "01090100003");
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 12, 30);
        ChatRoom first = roomService.createRoom("first", 2L);
        ChatRoom second = roomService.createRoom("second", 2L);
        ChatRoom alone = roomService.createRoom("alone", 1L);
        ChatRoom outside = roomService.createRoom("outside", 1L);
        for (ChatRoom room : List.of(first, second)) {
            em.persist(ChatRoomMember.builder().room(room).member(friend).build());
        }
        var mine = em.persist(ChatRoomMember.builder().room(first).member(viewer).build());
        mine.markRead(at);
        em.persist(ChatRoomMember.builder().room(second).member(viewer).build());
        em.persist(ChatRoomMember.builder().room(alone).member(viewer).build());
        em.persist(ChatRoomMember.builder().room(outside).member(stranger).build());

        save("at-read-time", first, friend, at);
        save("own", first, viewer, at.plusSeconds(1));
        save("incoming", first, friend, at.plusSeconds(1));
        save("removed", first, friend, at.plusSeconds(2)).setStatus(ChatMessageStatus.DELETED_FOR_ALL);
        var hidden = save("hidden", first, friend, at.plusSeconds(3));
        em.persist(ChatMessageHidden.builder().message(hidden).member(viewer).hiddenAt(at).build());
        save("new-1", second, friend, at.minusDays(1));
        save("new-2", second, friend, at.plusDays(1));
        save("outside", outside, stranger, at);
        first.setLastChatTime(at);
        second.setLastChatTime(at.plusDays(1));
        em.flush();
        em.clear();

        var stats = em.getEntityManager().unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long before = stats.getPrepareStatementCount();
            var rows = roomMembers.directory(viewer);
            assertThat(rows).extracting(row -> row.room().getId())
                    .containsExactly(second.getId(), first.getId(), alone.getId());
            assertThat(rows).extracting(ChatRoomRow::unreadCount).containsExactly(2L, 1L, 0L);
            assertThat(rows).extracting(ChatRoomRow::previewName).containsExactly("friend", "friend", "");
            assertThat(stats.getPrepareStatementCount() - before).isEqualTo(3);
        } finally {
            stats.setStatisticsEnabled(enabled);
        }
    }

    private Member chatMember(String name, String phone) {
        return em.persist(Member.builder().email(name + "@example.test").pwd("unused").name(name)
                .profile("profile.png").phone(phone).birth("2000-01-01").role(Role.USER).build());
    }

    @Test
    void recoveryUsesTimeAndIdAndExcludesHiddenMessagesAndOtherRooms() {
        Member member = em.persist(Member.builder().email("chat@example.test").pwd("unused").name("tester")
                .profile("profile.png").phone("01011112222").birth("2000-01-01").role(Role.USER).build());
        ChatRoom room = em.persist(ChatRoom.builder().roomId("room").name("room").count(1L).build());
        ChatRoom otherRoom = em.persist(ChatRoom.builder().roomId("other").name("other").count(1L).build());
        LocalDateTime at = LocalDateTime.of(2026, 11, 20, 10, 0);
        save("a", room, member, at);
        ChatMessage hidden = save("b", room, member, at);
        save("c", room, member, at);
        save("d", room, member, at.plusSeconds(1));
        save("e", otherRoom, member, at.plusSeconds(1));
        em.persist(ChatMessageHidden.builder().message(hidden).member(member).hiddenAt(at).build());
        em.flush();
        em.clear();

        assertThat(rooms.findForUpdateByRoomId(room.getRoomId()).getId()).isEqualTo(room.getId());
        assertThat(messages.findVisibleAfter(room, member, at, "a", PageRequest.of(0, 10)))
                .extracting(ChatMessage::getId).containsExactly("c", "d");
        assertThat(messages.findVisibleReference(room, member, "a")).isPresent();
        assertThat(messages.findVisibleReference(room, member, "b")).isEmpty();
        assertThat(messages.findVisibleReference(room, member, "e")).isEmpty();
        messages.findById("c").orElseThrow().deleteForAll();
        assertThat(messages.findVisibleReference(room, member, "c")).isEmpty();
    }

    @Test
    void pollsRequireMembershipAndMovingAChoiceKeepsOneVote() {
        Member member = em.persist(Member.builder().email("participant@example.test").pwd("unused").name("tester")
                .profile("profile.png").phone("01033334444").birth("2000-01-01").role(Role.USER).build());
        Member outsider = em.persist(Member.builder().email("outsider@example.test").pwd("unused").name("tester")
                .profile("profile.png").phone("01055556666").birth("2000-01-01").role(Role.USER).build());
        ChatRoom room = em.persist(ChatRoom.builder().roomId("poll-room").name("모임").count(1L).build());
        em.persist(ChatRoomMember.builder().member(member).room(room).build());
        ChatPollFacade facade = new ChatPollFacade(roomService, roomMembers, polls, votes,
                new TransactionRunner(transactionManager), mock(SimpMessagingTemplate.class));

        facade.create(room.getRoomId(), new ChatPollRequest("언제 모일까요?", List.of("토요일", "일요일"), 24), member);
        Long pollId = facade.list(room.getRoomId(), member).get(0).id();
        assertThatThrownBy(() -> facade.list(room.getRoomId(), outsider)).isInstanceOf(ResponseStatusException.class);
        facade.vote(room.getRoomId(), pollId, 0, member);
        facade.vote(room.getRoomId(), pollId, 1, member);
        ChatPollResponse result = facade.list(room.getRoomId(), member).get(0);
        assertThat(result.counts()).containsExactly(0L, 1L);
        assertThat(result.myChoice()).isEqualTo(1);

        roomMembers.delete(member, room);
        em.flush();
        em.clear();
        rooms.deleteByRoomId(room.getRoomId());
        em.flush();
        assertThat(votes.counts(List.of(pollId))).isEmpty();
    }

    @Test
    void messageSearchFindsKeyboardVariantsAndExcludesHiddenDeletedAndForeignMessages() {
        Member member = em.persist(Member.builder().email("search@example.test").pwd("unused").name("tester")
                .profile("profile.png").phone("01033337777").birth("2000-01-01").role(Role.USER).build());
        ChatRoom room = em.persist(ChatRoom.builder().roomId("search-room").name("room").count(1L).build());
        ChatRoom foreign = em.persist(ChatRoom.builder().roomId("foreign-room").name("room").count(1L).build());
        LocalDateTime now = LocalDateTime.of(2026, 12, 9, 12, 0);
        save("visible test", room, member, now);
        var hidden = save("hidden test", room, member, now);
        em.persist(ChatMessageHidden.builder().message(hidden).member(member).hiddenAt(now).build());
        save("deleted test", room, member, now).deleteForAll();
        save("foreign test", foreign, member, now);
        save("expired test", room, member, now.minusDays(1));
        em.flush();

        assertThat(messages.searchVisible(room, member, KeyboardSearch.containsPatterns("ㅅㄷㄴㅅ"),
                ChatMessage.CENSORED_MESSAGE, now.toLocalDate().atStartOfDay(), null, PageRequest.of(0, 20)))
                .extracting(result -> result.id()).containsExactly("visible test");
    }

    private ChatMessage save(String id, ChatRoom room, Member member, LocalDateTime at) {
        ChatMessage message = em.persist(ChatMessage.builder().id(id).room(room).member(member)
                .message(id).type(MessageType.TALK).build());
        message.changeRegisterTime(at);
        return message;
    }
}
