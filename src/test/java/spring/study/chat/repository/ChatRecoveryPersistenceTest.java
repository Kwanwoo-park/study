package spring.study.chat.repository;

import org.hibernate.Session;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;
import spring.study.H2JpaTest;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.dto.ChatPollRequest;
import spring.study.chat.dto.ChatPollResponse;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.dto.ChatSearchResult;
import spring.study.chat.dto.MobileChatRoomResponse;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatMessageHidden;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.entity.MessageType;
import spring.study.chat.facade.ChatPollApiFacade;
import spring.study.chat.facade.ChatRoomApiFacade;
import spring.study.chat.service.ChatMessageImgService;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatPollService;
import spring.study.chat.service.ChatPollVoteService;
import spring.study.chat.service.ChatPresenceService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.component.TransactionRunner;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.notification.service.NotificationService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@H2JpaTest
@Import({ChatPollService.class, ChatPollVoteService.class, ChatRoomService.class, ChatRoomMemberService.class,
        ChatMessageService.class, ChatMessageImgService.class})
class ChatRecoveryPersistenceTest {
    @Test
    void adminRoomsReturnNewestFirstWithParticipantCounts() {
        ChatRoom older = roomService.createRoom("먼저 만든 방", 3L);
        ChatRoom newer = roomService.createRoom("나중에 만든 방", 1L);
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
    void legacyDirectRoomNamesStayPrivateEvenAfterTheOtherParticipantLeaves() {
        Member viewer = chatMember("viewer", "01090100001");
        Member peer = chatMember("peer", "01090100002");
        ChatRoom room = em.persist(ChatRoom.builder().roomId("old-direct")
                .name(viewer.getEmail() + " " + peer.getEmail()).count(1L).build());
        roomMembers.save(viewer, room);
        assertThat(room.allowsJoin(peer)).isTrue();
        assertThat(roomMembers.details(room, viewer).name()).isEqualTo("1대1 대화");
        assertThat(MobileChatRoomResponse.from(room, List.of(), 0).name()).isEqualTo("1대1 대화");
        assertThat(roomService.adminRooms()).extracting(AdminChatRoom::name).containsExactly("1대1 대화");
        roomMembers.save(peer, room);
        assertThat(roomMembers.details(room, viewer).name()).isEqualTo(peer.getName());
        assertThat(roomMembers.details(room, viewer).direct()).isTrue();
    }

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
        ChatRoomMember mine = em.persist(ChatRoomMember.builder().room(first).member(viewer).build());
        mine.markRead(at);
        em.persist(ChatRoomMember.builder().room(second).member(viewer).build());
        em.persist(ChatRoomMember.builder().room(alone).member(viewer).build());
        em.persist(ChatRoomMember.builder().room(outside).member(stranger).build());

        save("at-read-time", first, friend, at);
        save("own", first, viewer, at.plusSeconds(1));
        save("incoming", first, friend, at.plusSeconds(1));
        save("removed", first, friend, at.plusSeconds(2)).setStatus(ChatMessageStatus.DELETED_FOR_ALL);
        ChatMessage hidden = save("hidden", first, friend, at.plusSeconds(3));
        em.persist(ChatMessageHidden.builder().message(hidden).member(viewer).hiddenAt(at).build());
        save("new-1", second, friend, at.minusDays(1));
        save("new-2", second, friend, at.plusDays(1));
        save("outside", outside, stranger, at);
        first.setLastChatTime(at);
        second.setLastChatTime(at.plusDays(1));
        em.flush();
        em.clear();

        assertStatements(3, () -> {
            List<ChatRoomRow> rows = roomMembers.directory(viewer);
            assertThat(rows).extracting(row -> row.room().getId())
                    .containsExactly(second.getId(), first.getId(), alone.getId());
            assertThat(rows).extracting(ChatRoomRow::unreadCount).containsExactly(2L, 1L, 0L);
            assertThat(rows).extracting(ChatRoomRow::previewName).containsExactly("friend", "friend", "");
        });
        assertStatements(1, () -> assertThat(roomMembers.unreadCount(viewer)).isEqualTo(3L));
    }

    @Test
    void historyLoadsSendersAndOrderedPhotosInTwoQueriesAndSkipsEmptyLookups() {
        Member reader = chatMember("reader", "01090100001");
        Member sender = chatMember("sender", "01090100002");
        ChatRoom room = roomService.createRoom("photos", 2L);
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 12, 30);
        save("first", room, reader, at).setType(MessageType.IMAGE);
        save("second", room, sender, at.plusSeconds(1)).setType(MessageType.IMAGE);
        save("missing", room, sender, at.plusSeconds(2)).setType(MessageType.IMAGE);
        ChatMessage hidden = save("hidden", room, sender, at.plusSeconds(3));
        hidden.setType(MessageType.IMAGE);
        em.persist(ChatMessageHidden.builder().message(hidden).member(reader).hiddenAt(at).build());
        ChatMessage deleted = save("deleted", room, sender, at.minusSeconds(1));
        deleted.setType(MessageType.IMAGE);
        deleted.deleteForAll();
        ChatMessage text = save("text", room, sender, at.minusSeconds(2));
        photo("first", "z.jpg");
        photo("hidden", "hidden.jpg");
        photo("deleted", "deleted.jpg");
        photo("second", "other.jpg");
        photo("first", "a.jpg");
        em.flush();
        em.clear();

        assertStatements(2, () -> {
            List<ChatMessageResponseDto> page = history.loadChatting(0, 3, room, reader);
            assertThat(page).extracting(ChatMessageResponseDto::getId).containsExactly("missing", "second", "first");
            assertThat(page).extracting(row -> row.getMember().name()).containsExactly("sender", "sender", "reader");
            Map<String, List<ChatMessageImg>> attachments = images.imagesByMessage(page);
            assertThat(attachments).containsOnlyKeys("first", "second", "missing");
            assertThat(attachments.get("first")).extracting(ChatMessageImg::getImgSrc).containsExactly("z.jpg", "a.jpg");
            assertThat(attachments.get("second")).extracting(ChatMessageImg::getImgSrc).containsExactly("other.jpg");
            assertThat(attachments.get("missing")).isEmpty();
        });
        assertStatements(1, () -> assertThat(history.visibleReferenceIds(room, reader,
                List.of("first", "second", "hidden", "deleted", "missing", "text")))
                .containsExactlyInAnyOrder("first", "second", "missing", "text"));
        List<ChatMessageResponseDto> withoutPhotos = List.of(new ChatMessageResponseDto(text), new ChatMessageResponseDto(deleted));
        assertStatements(0, () -> assertThat(images.imagesByMessage(withoutPhotos)).isEmpty());
        assertThat(images.images(room, reader, null).images()).extracting(row -> row.imgSrc())
                .containsExactly("a.jpg", "other.jpg", "z.jpg");
    }

    private void photo(String messageId, String src) {
        em.persist(ChatMessageImg.builder().messageId(messageId).imgSrc(src).build());
    }

    private void assertStatements(long expected, Runnable read) {
        Statistics stats = em.getEntityManager().unwrap(Session.class).getSessionFactory().getStatistics();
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
        Member member = chatMember("chat", "01011112222");
        ChatRoom room = em.persist(ChatRoom.builder().roomId("room").name("room").count(1L).build());
        ChatRoom otherRoom = em.persist(ChatRoom.builder().roomId("other").name("other").count(1L).build());
        LocalDateTime at = LocalDateTime.of(2026, 11, 20, 10, 0);
        save("a", room, member, at);
        ChatMessage hidden = save("b", room, member, at);
        ChatMessage cursor = save("c", room, member, at);
        save("d", room, member, at.plusSeconds(1));
        save("e", otherRoom, member, at.plusSeconds(1));
        em.persist(ChatMessageHidden.builder().message(hidden).member(member).hiddenAt(at).build());
        em.flush();
        em.clear();

        assertThat(rooms.findForUpdateByRoomId(room.getRoomId()).getId()).isEqualTo(room.getId());
        Slice<ChatMessageResponseDto> first = messages.findVisibleAfter(room, member, at, "a", PageRequest.of(0, 1));
        assertThat(first.getContent()).extracting(ChatMessageResponseDto::getId).containsExactly("c");
        assertThat(first.hasNext()).isTrue();
        assertThat(messages.existsVisibleAfter(room, member, at, "c")).isTrue();
        Slice<ChatMessageResponseDto> last = history.loadAfter(room, member, cursor, 1);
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
        Member member = chatMember("participant", "01033334444");
        Member outsider = chatMember("outsider", "01055556666");
        ChatRoom room = em.persist(ChatRoom.builder().roomId("poll-room").name("모임").count(1L).build());
        em.persist(ChatRoomMember.builder().member(member).room(room).build());
        ChatPollApiFacade facade = new ChatPollApiFacade(roomService, roomMembers, polls, votes,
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
    void messageSearchPagesOnlyVisibleKeyboardMatchesInTheRequestedPeriod() {
        Member member = chatMember("search", "01033337777");
        ChatRoom room = em.persist(ChatRoom.builder().roomId("search-room").name("room").count(1L).build());
        ChatRoom foreign = em.persist(ChatRoom.builder().roomId("foreign-room").name("room").count(1L).build());
        LocalDateTime now = LocalDateTime.of(2026, 12, 9, 12, 0);
        for (int i = 0; i < 51; i++) save("test-" + i, room, member, now.plusSeconds(i));
        ChatMessage hidden = save("hidden test", room, member, now);
        em.persist(ChatMessageHidden.builder().message(hidden).member(member).hiddenAt(now).build());
        save("deleted test", room, member, now).deleteForAll();
        save("foreign test", foreign, member, now);
        save("expired test", room, member, now.minusDays(1));
        em.flush();

        LocalDateTime start = now.toLocalDate().atStartOfDay();
        Slice<ChatSearchResult> first = history.search(room, member, "ㅅㄷㄴㅅ", start, null, 0);
        Slice<ChatSearchResult> second = history.search(room, member, "ㅅㄷㄴㅅ", start, null, 1);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.getContent()).hasSize(50);
        assertThat(first.getContent().get(0).id()).isEqualTo("test-50");
        assertThat(second.hasNext()).isFalse();
        assertThat(second.getContent()).extracting(hit -> hit.id()).containsExactly("test-0");
    }

    private ChatMessage save(String id, ChatRoom room, Member member, LocalDateTime at) {
        ChatMessage message = em.persist(ChatMessage.builder().id(id).room(room).member(member)
                .message(id).type(MessageType.TALK).build());
        message.changeRegisterTime(at);
        return message;
    }

    @Test
    void hubShowsOnlyVisibleUnreadRepliesToMyOwnMessageInTheSameRoom() {
        Member viewer = chatMember("reader","01090100001");
        Member other = chatMember("friend","01090100002");
        ChatRoom room = roomService.createRoom("fixture", 2L);
        ChatRoom elsewhere = roomService.createRoom("other", 2L);
        LocalDateTime start = LocalDateTime.now().minusMinutes(3).withNano(0);
        roomMembers.save(viewer, room).markRead(start);
        roomMembers.save(viewer, elsewhere);
        roomMembers.save(other, room);
        save("mine", room, viewer, start.minusSeconds(2));
        save("other", room, other, start.minusSeconds(1));
        save("normal", room, other, start.plusSeconds(1));
        save("not-for-me", room, other, start.plusSeconds(2)).setReplyToId("other");
        save("different-room", elsewhere, other, start.plusSeconds(3)).setReplyToId("mine");
        ChatMessage hidden = save("hidden", room, other, start.plusSeconds(4));
        hidden.setReplyToId("mine");
        em.persist(ChatMessageHidden.builder().message(hidden).member(viewer).hiddenAt(start).build());
        ChatMessage deleted = save("deleted", room, other, start.plusSeconds(5));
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
        Member viewer = chatMember("reader","01090100001");
        Member other = chatMember("friend","01090100002");
        ChatRoom room = roomService.createRoom("shared", 2L);
        LocalDateTime start = LocalDateTime.now().minusMinutes(3).withNano(0);
        roomMembers.save(viewer, room).markRead(start);
        roomMembers.save(other, room);
        save("a", room, other, start.plusMinutes(1));
        save("b", room, other, start.plusMinutes(1));
        em.flush();
        ChatRoomApiFacade app = roomFacade();
        ChatRoomApiFacade web = roomFacade();
        app.active(room.getRoomId(), viewer, null);
        em.clear();
        assertThat(roomMembers.directory(viewer)).extracting(ChatRoomRow::unreadCount).containsExactly(2L);
        app.active(room.getRoomId(), viewer, "a");
        em.clear();
        assertThat(roomMembers.directory(viewer)).extracting(ChatRoomRow::unreadCount).containsExactly(1L);
        web.active(room.getRoomId(), viewer, "b");
        em.clear();
        app.active(room.getRoomId(), viewer, "a");
        assertThat(roomMembers.advance(viewer, room, start, "earlier")).isFalse();
        assertThat(roomMembers.directory(viewer)).extracting(ChatRoomRow::unreadCount).containsExactly(0L);
        Map<?, ?> body = (Map<?, ?>) app.rooms(viewer).getBody();
        assertThat((List<?>) body.get("list"))
                .singleElement().isInstanceOfSatisfying(MobileChatRoomResponse.class,
                        row -> assertThat(row.unreadCount()).isZero());
    }

    private ChatRoomApiFacade roomFacade() {
        return new ChatRoomApiFacade(roomService, roomMembers, null, mock(ChatPresenceService.class),
                history, mock(NotificationService.class));
    }

    @Test
    void cursorSurvivesHiddenMessagesAndIdenticalTimestamps() {
        Member reader = chatMember("reader","01090100001");
        Member sender = chatMember("sender","01090100002");
        ChatRoom room = roomService.createRoom("fixture", 2L);
        roomMembers.save(reader,room);
        roomMembers.save(sender,room);
        LocalDateTime start = LocalDateTime.now().minusMinutes(3).withNano(0);
        save("m1",room,sender,start);
        save("m2",room,sender,start.plusSeconds(1));
        ChatMessage boundary = save("m3",room,sender,start.plusSeconds(1));
        ChatMessage latest = save("m4",room,sender,start.plusSeconds(3));
        em.flush();
        assertThat(history.loadChatting(0, 2, room, reader))
                .extracting(ChatMessageResponseDto::getId).containsExactly("m4", "m3");
        em.persist(ChatMessageHidden.builder().message(latest).member(reader).hiddenAt(LocalDateTime.now()).build());
        em.flush();
        em.persist(ChatMessageHidden.builder().message(boundary).member(reader).hiddenAt(LocalDateTime.now()).build());
        em.flush();
        assertThat(history.loadBefore(room, reader, start.plusSeconds(1) + "|m3", 2))
                .extracting(ChatMessageResponseDto::getId).containsExactly("m2", "m1");
    }
}
