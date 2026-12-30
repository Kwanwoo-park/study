package spring.study.chat.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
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

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Map<Long, ChatRoomMember> lockParticipants(ChatRoom room) {
        Map<Long, ChatRoomMember> participants = new HashMap<>();
        for (ChatRoomMember membership : chatRoomMemberRepository.lockParticipants(room)) {
            participants.put(membership.getMember().getId(), membership);
        }
        return participants;
    }

    @Transactional(readOnly = true)
    public ChatRoomMember requireMembership(Member member, ChatRoom room) {
        ChatRoomMember membership = room == null ? null : find(member, room);
        if (membership == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "참여 중인 채팅방이 없습니다.");
        return membership;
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
        List<ChatRoomMemberRepository.DirectoryRoom> rooms = chatRoomMemberRepository.roomsOf(viewer);
        if (rooms.isEmpty()) return List.of();
        return rows(viewer, rooms, chatRoomMemberRepository.unreadByRoom(viewer, ChatMessageStatus.ACTIVE));
    }

    @Transactional(readOnly = true)
    public long unreadCount(Member viewer) {
        return chatRoomMemberRepository.unreadCount(viewer, ChatMessageStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public List<ChatRoomRow> unreadReplies(Member viewer) {
        List<ChatRoomMemberRepository.ReplyRoom> replies = chatRoomMemberRepository.repliesByRoom(viewer, ChatMessageStatus.ACTIVE,
                PageRequest.of(0, 5));
        if (replies.isEmpty()) return List.of();
        Map<Long, ChatRoom> rooms = new HashMap<>();
        List<Long> ids = replies.stream().map(ChatRoomMemberRepository.ReplyRoom::getRoomKey).toList();
        chatRoomMemberRepository.withParticipants(ids).forEach(r -> rooms.put(r.getId(), r));
        return replies.stream().filter(hit -> rooms.containsKey(hit.getRoomKey())).map(hit -> {
            ChatRoom room = rooms.get(hit.getRoomKey());
            return ChatRoomRow.forViewer(room, viewer, room.getChatRoomMembers(), hit.getUnread(), hit.getMessageId());
        }).toList();
    }

    private List<ChatRoomRow> rows(Member viewer, List<ChatRoomMemberRepository.DirectoryRoom> rooms,
                                   List<? extends ChatRoomMemberRepository.RoomUnread> counts) {
        Map<Long, List<Member>> participants = new HashMap<>();
        for (ChatRoomMemberRepository.DirectoryPeer peer : chatRoomMemberRepository.otherParticipants(viewer)) {
            participants.computeIfAbsent(peer.getRoomKey(), key -> new ArrayList<>()).add(peer.getParticipant());
        }
        Map<Long, Long> unread = new HashMap<>();
        for (ChatRoomMemberRepository.RoomUnread count : counts) {
            unread.put(count.getRoomKey(), count.getUnread());
        }

        return rooms.stream().map(mine -> {
            ChatRoom room = mine.getRoom();
            return new ChatRoomRow(room, participants.getOrDefault(room.getId(), List.of()),
                    unread.getOrDefault(room.getId(), 0L), null, mine.getTitleAlias());
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<ChatRoomMember> findMember(ChatRoom room, Member member) {
        return chatRoomMemberRepository.findByRoomAndMemberNot(room, member);
    }

    @Transactional
    public void subCount(Member member) {
        for (ChatRoom room : chatRoomMemberRepository.lockForWithdrawal(member)) {
            handOff(member,room);
            room.subCount();
        }
    }

    @Transactional(readOnly = true)
    public List<ChatRoomMember> find(ChatRoom room) {
        return chatRoomMemberRepository.findByRoom(room);
    }

    @Transactional(readOnly = true)
    public ChatRoomDetailsResponse details(ChatRoom room, Member viewer) {
        List<ChatRoomMember> memberships = chatRoomMemberRepository.findByRoomOrderByMember_NameAscMember_IdAsc(room);
        ChatRoomRow row = ChatRoomRow.forViewer(room, viewer, memberships, 0, null);
        List<ChatRoomParticipant> members = memberships.stream()
                .map(ChatRoomMember::getMember)
                .map(member -> new ChatRoomParticipant(member.getName(), member.getEmail(), member.getProfile(), member.getId().equals(viewer.getId())))
                .toList();

        return new ChatRoomDetailsResponse(room.getRoomId(), row.title(), members, room.groupName() == null,
                row.alias(), room.groupName(), room.canRename(viewer), row.participantCount(), row.showParticipantCount());
    }

    @Transactional
    public void delete(Member member, ChatRoom room) {
        handOff(member, room);
        chatRoomMemberRepository.deleteByMemberAndRoom(member, room);
    }

    public void delete(Member member) {
        chatRoomMemberRepository.deleteByMember(member);
    }

    private void handOff(Member leaving, ChatRoom room) {
        List<Member> others = chatRoomMemberRepository.remaining(room, leaving);
        if (others.isEmpty()) return;
        Member next = others.stream().filter(m -> m.getId().equals(room.getHostId())).findFirst()
                .orElseGet(() -> others.stream().filter(m -> m.getId().equals(room.getDeputyId())).findFirst().orElse(others.get(0)));
        if (room.groupName()!=null && others.stream().noneMatch(m->m.getId().equals(room.getHostId())))
            room.setHostId(next.getId());
        if (leaving.getId().equals(room.getDeputyId()) || Objects.equals(room.getHostId(),room.getDeputyId()))
            room.setDeputyId(null);
        chatRoomMemberRepository.handOff(room, leaving, next);
        chatRoomMemberRepository.preserveTasks(room, leaving, next);
    }
}
