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
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.dto.ChatPollRequest;
import spring.study.chat.dto.ChatPollResponse;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageHidden;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.ChatPollFacade;
import spring.study.chat.service.ChatMessageImgService;
import spring.study.chat.service.ChatMessageService;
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
@Import({ChatPollService.class, ChatPollVoteService.class, ChatRoomService.class, ChatRoomMemberService.class,
        ChatMessageService.class, ChatMessageImgService.class})
class ChatRecoveryPersistenceTest {
    @Test
    void adminRoomsReturnNewestFirstWithParticipantCounts() {
        var older = roomService.createRoom("먼저 만든 방", 3L);
        var newer = roomService.createRoom("나중에 만든 방", 1L);
        assertThat(roomService.adminRooms()).containsExactly(
                new AdminChatRoom(newer.getRoomId(), "나중에 만든 방", 1L),
                new AdminChatRoom(older.getRoomId(), "먼저 만든 방", 3L));
        assertThat(roomService.adminRooms("나중", 0).getContent()).extracting(AdminChatRoom::roomId)
                .containsExactly(newer.getRoomId());
        assertThat(roomService.adminRooms(older.getRoomId(), 0).getContent()).extracting(AdminChatRoom::roomId)
                .containsExactly(older.getRoomId());
        assertThat(roomService.adminRooms("", 1).getContent()).isEmpty();
    }

    @Autowired private TestEntityManager em;
    @Autowired private ChatMessageRepository messages;
    @Autowired private ChatMessageService history;
    @Autowired private ChatMessageImgService images;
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

        assertStatements(3, () -> {
            var rows = roomMembers.directory(viewer);
            assertThat(rows).extracting(row -> row.room().getId())
                    .containsExactly(second.getId(), first.getId(), alone.getId());
            assertThat(rows).extracting(ChatRoomRow::unreadCount).containsExactly(2L, 1L, 0L);
            assertThat(rows).extracting(ChatRoomRow::previewName).containsExactly("friend", "friend", "");
        });
    }

    @Test
    void historyLoadsSendersAndOrderedPhotosInTwoQueriesAndSkipsEmptyLookups() {
        var reader = chatMember("reader", "01090100001");
        var sender = chatMember("sender", "01090100002");
        var room = roomService.createRoom("photos", 2L);
        var at = LocalDateTime.of(2026, 12, 1, 12, 30);
        save("first", room, reader, at).setType(MessageType.IMAGE);
        save("second", room, sender, at.plusSeconds(1)).setType(MessageType.IMAGE);
        save("missing", room, sender, at.plusSeconds(2)).setType(MessageType.IMAGE);
        var hidden = save("hidden", room, sender, at.plusSeconds(3));
        hidden.setType(MessageType.IMAGE);
        em.persist(ChatMessageHidden.builder().message(hidden).member(reader).hiddenAt(at).build());
        var deleted = save("deleted", room, sender, at.minusSeconds(1));
        deleted.setType(MessageType.IMAGE);
        deleted.deleteForAll();
        var text = save("text", room, sender, at.minusSeconds(2));
        photo("first", "z.jpg");
        photo("hidden", "hidden.jpg");
        photo("deleted", "deleted.jpg");
        photo("second", "other.jpg");
        photo("first", "a.jpg");
        em.flush();
        em.clear();

        assertStatements(2, () -> {
            var page = history.loadChatting(0, 3, room, reader);
            assertThat(page).extracting(ChatMessageResponseDto::getId).containsExactly("missing", "second", "first");
            assertThat(page).extracting(row -> row.getMember().getName()).containsExactly("sender", "sender", "reader");
            var attachments = images.imagesByMessage(page);
            assertThat(attachments).containsOnlyKeys("first", "second", "missing");
            assertThat(attachments.get("first")).extracting(ChatMessageImg::getImgSrc).containsExactly("z.jpg", "a.jpg");
            assertThat(attachments.get("second")).extracting(ChatMessageImg::getImgSrc).containsExactly("other.jpg");
            assertThat(attachments.get("missing")).isEmpty();
        });
        var withoutPhotos = List.of(new ChatMessageResponseDto(text), new ChatMessageResponseDto(deleted));
        assertStatements(0, () -> assertThat(images.imagesByMessage(withoutPhotos)).isEmpty());
        assertThat(images.images(room, reader, null).images()).extracting(row -> row.imgSrc())
                .containsExactly("a.jpg", "other.jpg", "z.jpg");
    }

    private void photo(String messageId, String src) {
        em.persist(ChatMessageImg.builder().messageId(messageId).imgSrc(src).build());
    }

    private void assertStatements(long expected, Runnable read) {
        var stats = em.getEntityManager().unwrap(Session.class).getSessionFactory().getStatistics();
        boolean enabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            long before = stats.getPrepareStatementCount();
            read.run();
            assertThat(stats.getPrepareStatementCount() - before).isEqualTo(expected);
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
        var first = messages.findVisibleAfter(room, member, at, "a", PageRequest.of(0, 1));
        assertThat(first.getContent()).extracting(ChatMessage::getId).containsExactly("c");
        assertThat(first.hasNext()).isTrue();
        assertThat(messages.existsVisibleAfter(room, member, at, "c")).isTrue();
        var last = history.loadAfter(room, member, first.getContent().get(0), 1);
        assertThat(last.getContent()).extracting(ChatMessageResponseDto::getId).containsExactly("d");
        assertThat(last.hasNext()).isFalse();
        assertThat(messages.existsVisibleAfter(room, member, at.plusSeconds(1), "d")).isFalse();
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

    @Test
    void messageSearchReturnsTheRemainingHitsOnTheSecondPage() {
        var member = chatMember("pages", "01090100123");
        var room = em.persist(ChatRoom.builder().roomId("many-results").name("room").count(1L).build());
        var now = LocalDateTime.of(2026, 12, 9, 12, 0);
        for (int i = 0; i < 51; i++) save("match-" + i, room, member, now.plusSeconds(i));
        em.flush();

        var query = KeyboardSearch.containsPatterns("match");
        var first = messages.searchVisible(room, member, query, ChatMessage.CENSORED_MESSAGE, null, null, PageRequest.of(0, 50));
        var second = messages.searchVisible(room, member, query, ChatMessage.CENSORED_MESSAGE, null, null, PageRequest.of(1, 50));
        assertThat(first.hasNext()).isTrue();
        assertThat(first.getContent()).hasSize(50);
        assertThat(first.getContent().get(0).id()).isEqualTo("match-50");
        assertThat(second.hasNext()).isFalse();
        assertThat(second.getContent()).extracting(hit -> hit.id()).containsExactly("match-0");
    }

    private ChatMessage save(String id, ChatRoom room, Member member, LocalDateTime at) {
        ChatMessage message = em.persist(ChatMessage.builder().id(id).room(room).member(member)
                .message(id).type(MessageType.TALK).build());
        message.changeRegisterTime(at);
        return message;
    }

    @Test
    void hubShowsOnlyVisibleUnreadRepliesToMyOwnMessageInTheSameRoom() {
        var viewer = chatMember("reader","01090100001");
        var other = chatMember("friend","01090100002");
        var room = roomService.createRoom("fixture", 2L);
        var elsewhere = roomService.createRoom("other", 2L);
        var start = LocalDateTime.now().minusMinutes(3).withNano(0);
        roomMembers.save(viewer, room).markRead(start);
        roomMembers.save(viewer, elsewhere);
        roomMembers.save(other, room);
        save("mine", room, viewer, start.minusSeconds(2));
        save("other", room, other, start.minusSeconds(1));
        save("normal", room, other, start.plusSeconds(1));
        save("not-for-me", room, other, start.plusSeconds(2)).setReplyToId("other");
        save("different-room", elsewhere, other, start.plusSeconds(3)).setReplyToId("mine");
        var hidden = save("hidden", room, other, start.plusSeconds(4));
        hidden.setReplyToId("mine");
        em.persist(ChatMessageHidden.builder().message(hidden).member(viewer).hiddenAt(start).build());
        var deleted = save("deleted", room, other, start.plusSeconds(5));
        deleted.setReplyToId("mine");
        deleted.setStatus(ChatMessageStatus.DELETED_FOR_ALL);
        assertThat(roomMembers.unreadReplies(viewer)).isEmpty();
        save("reply", room, other, start.plusSeconds(6)).setReplyToId("mine");
        assertThat(roomMembers.unreadReplies(viewer)).extracting(ChatRoomRow::unreadCount).containsExactly(1L);
        roomMembers.advance(viewer, room, start.plusSeconds(6), "reply");
        em.clear();
        assertThat(roomMembers.unreadReplies(viewer)).isEmpty();
    }

    @Test
    void webAndAppReadPositionsConvergeEvenWithLateUpdatesForTheSameTimestamp() {
        var viewer = chatMember("reader","01090100001");
        var other = chatMember("friend","01090100002");
        var room = roomService.createRoom("shared", 2L);
        var start = LocalDateTime.now().minusMinutes(3).withNano(0);
        roomMembers.save(viewer, room).markRead(start);
        roomMembers.save(other, room);
        save("a", room, other, start.plusMinutes(1));
        save("b", room, other, start.plusMinutes(1));
        em.flush();
        var app = new spring.study.chat.facade.ChatRoomFacade(roomService, roomMembers, null,
                mock(spring.study.chat.service.ChatPresenceService.class),
                new spring.study.chat.service.ChatMessageService(messages),
                mock(spring.study.notification.service.NotificationService.class));
        var web = new spring.study.chat.facade.ChatRoomFacade(roomService, roomMembers, null,
                mock(spring.study.chat.service.ChatPresenceService.class),
                new spring.study.chat.service.ChatMessageService(messages),
                mock(spring.study.notification.service.NotificationService.class));
        app.active(room.getRoomId(), viewer, "a");
        em.clear();
        assertThat(roomMembers.directory(viewer)).extracting(ChatRoomRow::unreadCount).containsExactly(1L);
        web.active(room.getRoomId(), viewer, "b");
        em.clear();
        app.active(room.getRoomId(), viewer, "a");
        app.active(room.getRoomId(), viewer, null);
        assertThat(roomMembers.directory(viewer)).extracting(ChatRoomRow::unreadCount).containsExactly(0L);
        var body = (java.util.Map<?, ?>) app.rooms(viewer).getBody();
        assertThat((List<?>) body.get("list"))
                .singleElement().isInstanceOfSatisfying(spring.study.chat.dto.MobileChatRoomResponse.class,
                        row -> assertThat(row.unreadCount()).isZero());
    }

    @Test
    void onlyExplicitReadsAdvanceTheRoomDirectory() {
        var reader = chatMember("reader","01090100001");
        var sender = chatMember("sender","01090100002");
        var room = roomService.createRoom("fixture", 2L);
        var start = LocalDateTime.now().minusMinutes(3).withNano(0);
        roomMembers.save(reader,room).markRead(start);
        roomMembers.save(sender,room);
        save("unseen", room, sender, start.plusMinutes(1));
        em.flush();
        assertThat(roomMembers.directory(reader)).extracting(ChatRoomRow::unreadCount).containsExactly(1L);

        var active = new spring.study.chat.facade.ChatRoomFacade(roomService, roomMembers, null,
                mock(spring.study.chat.service.ChatPresenceService.class),
                mock(spring.study.chat.service.ChatMessageService.class),
                mock(spring.study.notification.service.NotificationService.class));
        active.active(room.getRoomId(), reader, null);
        em.flush();
        em.clear();
        assertThat(roomMembers.directory(reader)).extracting(ChatRoomRow::unreadCount).containsExactly(1L);
        var timestamp = messages.findById("unseen").orElseThrow().getRegisterTime();
        assertThat(roomMembers.advance(reader, room, timestamp, "unseen")).isTrue();
        assertThat(roomMembers.advance(reader, room, start, "earlier")).isFalse();
        em.clear();
        assertThat(roomMembers.directory(reader)).extracting(ChatRoomRow::unreadCount).containsExactly(0L);
    }

    @Test
    void cursorSurvivesHiddenMessagesAndIdenticalTimestamps() {
        var reader = chatMember("reader","01090100001");
        var sender = chatMember("sender","01090100002");
        var room = roomService.createRoom("fixture", 2L);
        roomMembers.save(reader,room);
        roomMembers.save(sender,room);
        var start = LocalDateTime.now().minusMinutes(3).withNano(0);
        save("m1",room,sender,start);
        save("m2",room,sender,start.plusSeconds(1));
        var boundary = save("m3",room,sender,start.plusSeconds(1));
        var latest = save("m4",room,sender,start.plusSeconds(3));
        em.flush();
        var order = org.springframework.data.domain.Sort.by("registerTime","id").descending();
        assertThat(messages.findVisibleByRoom(room, reader, PageRequest.of(0,2,order)))
            .extracting(ChatMessage::getId).containsExactly("m4","m3");
        em.persist(ChatMessageHidden.builder().message(latest).member(reader).hiddenAt(LocalDateTime.now()).build());
        em.flush();
        em.persist(ChatMessageHidden.builder().message(boundary).member(reader).hiddenAt(LocalDateTime.now()).build());
        em.flush();
        assertThat(messages.findVisibleBefore(room, reader, start.plusSeconds(1), "m3", PageRequest.of(0, 2)))
                .extracting(ChatMessage::getId).containsExactly("m2", "m1");
    }
}
