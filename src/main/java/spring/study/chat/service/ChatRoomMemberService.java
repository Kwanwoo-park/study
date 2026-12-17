package spring.study.chat.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.dto.ChatRoomDetailsResponse;
import spring.study.chat.dto.ChatRoomParticipant;
import spring.study.chat.dto.ChatRoomRow;
import spring.study.chat.entity.ChatMessageStatus;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.repository.ChatRoomMemberRepository;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatRoomMemberService {
    private final ChatRoomMemberRepository chatRoomMemberRepository;

    @Transactional
    public ChatRoomMember save(Member member, ChatRoom room) {
        return chatRoomMemberRepository.save(ChatRoomMember.builder()
                .member(member)
                .room(room)
                .build()
        );
    }

    @Transactional(readOnly = true)
    public Boolean exist(Member member, ChatRoom room) {
        return chatRoomMemberRepository.existsByMemberAndRoom(member, room);
    }

    @Transactional(readOnly = true)
    public boolean canReceive(String email, String roomId) {
        return chatRoomMemberRepository.findSubscriber(email, roomId)
                .filter(member -> !member.isAccessBlocked())
                .isPresent();
    }

    @Transactional(readOnly = true)
    public ChatRoomMember find(Member member, ChatRoom room) {
        return chatRoomMemberRepository.findByMemberAndRoom(member, room);
    }

    @Transactional
    public boolean updatePushMute(Member member, ChatRoom room, boolean muted) {
        ChatRoomMember participant = find(member, room);
        if (participant == null) throw new spring.study.common.exception.ResourceNotFoundException("채팅방을 찾을 수 없습니다");
        participant.setPushMuted(muted);
        return muted;
    }

    @Transactional
    public boolean advance(Member member, ChatRoom room, LocalDateTime time, String id) {
        return chatRoomMemberRepository.advance(room, member, time, id) > 0;
    }

    @Transactional(readOnly = true)
    public List<ChatRoomRow> directory(Member viewer) {
        var rooms = chatRoomMemberRepository.roomsOf(viewer);
        if (rooms.isEmpty()) return List.of();
        return rows(viewer, rooms, chatRoomMemberRepository.unreadByRoom(viewer, ChatMessageStatus.ACTIVE));
    }

    @Transactional(readOnly = true)
    public List<ChatRoomRow> unreadReplies(Member viewer) {
        var replies = chatRoomMemberRepository.repliesByRoom(viewer, ChatMessageStatus.ACTIVE,
                PageRequest.of(0, 5));
        if (replies.isEmpty()) return List.of();
        Map<Long, ChatRoom> rooms = new HashMap<>();
        chatRoomMemberRepository.roomsOf(viewer).forEach(room -> rooms.put(room.getId(), room));
        var ordered = replies.stream().map(count -> rooms.get(count.getRoomKey())).filter(Objects::nonNull).toList();
        return rows(viewer, ordered, replies);
    }

    private List<ChatRoomRow> rows(Member viewer, List<ChatRoom> rooms,
                                   List<ChatRoomMemberRepository.RoomUnread> counts) {
        Map<Long, List<Member>> participants = new HashMap<>();
        for (ChatRoomMember peer : chatRoomMemberRepository.otherParticipants(viewer)) {
            participants.computeIfAbsent(peer.getRoom().getId(), key -> new ArrayList<>()).add(peer.getMember());
        }
        Map<Long, Long> unread = new HashMap<>();
        for (var count : counts) {
            unread.put(count.getRoomKey(), count.getUnread());
        }

        return rooms.stream().map(room -> new ChatRoomRow(room,
                participants.getOrDefault(room.getId(), List.of()),
                unread.getOrDefault(room.getId(), 0L))).toList();
    }

    @Transactional(readOnly = true)
    public List<ChatRoomMember> findMember(ChatRoom room, Member member) {
        return chatRoomMemberRepository.findByRoomAndMemberNot(room, member);
    }

    @Transactional
    public void subCount(Member member) {
        for (ChatRoomMember roomMember : chatRoomMemberRepository.findByMember(member)) {
            roomMember.getRoom().subCount();
        }
    }

    @Transactional(readOnly = true)
    public List<ChatRoomMember> find(ChatRoom room) {
        return chatRoomMemberRepository.findByRoom(room);
    }

    @Transactional(readOnly = true)
    public ChatRoomDetailsResponse details(ChatRoom room, Member viewer) {
        List<ChatRoomParticipant> members = chatRoomMemberRepository.findByRoomOrderByMember_NameAscMember_IdAsc(room).stream()
                .map(ChatRoomMember::getMember)
                .map(member -> new ChatRoomParticipant(member.getName(), member.getEmail(), member.getProfile(), member.getId().equals(viewer.getId())))
                .toList();

        return new ChatRoomDetailsResponse(room.getRoomId(), room.getName(), members);
    }

    public void delete(Member member, ChatRoom room) {
        chatRoomMemberRepository.deleteByMemberAndRoom(member, room);
    }

    public void delete(Member member) {
        chatRoomMemberRepository.deleteByMember(member);
    }

    @Transactional(readOnly = true)
    public String firstReply(Member viewer, ChatRoom room) {
        return chatRoomMemberRepository.replyTargets(viewer, room, ChatMessageStatus.ACTIVE, PageRequest.of(0, 1))
                .stream().findFirst().orElse(null);
    }
}
