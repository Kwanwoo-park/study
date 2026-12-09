package spring.study.chat.service;

import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import spring.study.chat.dto.ChatRoomDetailsResponse;
import spring.study.chat.dto.ChatRoomParticipant;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.member.entity.Member;
import spring.study.chat.repository.ChatRoomMemberRepository;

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
    public void markRead(Member member, ChatRoom room) {
        ChatRoomMember roomMember = find(member, room);

        if (roomMember != null) {
            roomMember.markRead(LocalDateTime.now());
        }
    }

    @Transactional(readOnly = true)
    public List<ChatRoom> find(Member member) {
        List<ChatRoomMember> list = chatRoomMemberRepository.findByMember(member);

        return list.stream().map(ChatRoomMember::getRoom)
                .sorted(Comparator.comparing(
                            ChatRoom::getLastChatTime,
                            Comparator.nullsFirst(Comparator.naturalOrder())
                    ).reversed()
                ).toList();
    }

    @Transactional(readOnly = true)
    public HashMap<String, List<Member>> findMember(List<ChatRoom> rooms, Member member) {
        HashMap<String, List<Member>> map = new HashMap<>();

        for (ChatRoom room : rooms) {
            map.put(room.getRoomId(), chatRoomMemberRepository.findByRoomAndMemberNot(room, member).stream().map(ChatRoomMember::getMember).toList());
        }

        return map;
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
}
