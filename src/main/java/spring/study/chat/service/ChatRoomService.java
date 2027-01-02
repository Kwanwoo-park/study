package spring.study.chat.service;

import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.dto.ChatRoomResponseDto;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.repository.ChatRoomRepository;
import spring.study.common.component.PageQueries;
import spring.study.common.dto.PageView;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatRoomService {
    private static final int ADMIN_ROOM_PAGE_SIZE = 30;
    private final ChatRoomRepository chatRoomRepository;

    @Transactional
    public ChatRoom createRoom(String name, Long count) {
        return createRoom(name, count, false);
    }

    @Transactional
    public ChatRoom createDirectRoom(Member first, Member second) {
        ChatRoom room = createRoom("1대1 대화", 2L, true);
        room.setDirectPair(ChatRoom.pair(first.getId(), second.getId()));
        return room;
    }

    private ChatRoom createRoom(String name, long count, boolean direct) {
        ChatRoom room = ChatRoom.builder()
                .roomId(UUID.randomUUID().toString())
                .name(name)
                .count(count)
                .build();
        room.setDirectRoom(direct);

        return chatRoomRepository.save(room);
    }

    @Transactional(readOnly = true)
    public PageView<ChatRoomResponseDto> findAll(Integer page, Integer size) {
        Page<ChatRoom> list = chatRoomRepository.findAll(PageRequest.of(page, size, Sort.by("id").descending()));
        return PageView.of(list.map(ChatRoomResponseDto::new));
    }

    @Transactional(readOnly = true)
    public Slice<AdminChatRoom> adminRooms(String query, int page) {
        if (query.length() > 100 || !PageQueries.validOffset(page, ADMIN_ROOM_PAGE_SIZE)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색어 또는 페이지를 확인해 주세요");
        }
        return chatRoomRepository.adminRooms(query.strip(), PageRequest.of(page, ADMIN_ROOM_PAGE_SIZE));
    }

    @Transactional(readOnly = true)
    public List<AdminChatRoom> adminRooms() {
        return chatRoomRepository.adminRooms();
    }

    @Transactional(readOnly = true)
    public ChatRoom find(String roomId) {
        return chatRoomRepository.findByRoomId(roomId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ChatRoom findForUpdate(String roomId) {
        return chatRoomRepository.findForUpdateByRoomId(roomId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public ChatRoom direct(Member first, Member second) {
        // A locking scan over every legacy room name would also block unrelated conversations.
        String code = chatRoomRepository.directCode(ChatRoom.pair(first.getId(), second.getId()));
        if (code == null) {
            List<String> names = List.of(first.getEmail() + " " + second.getEmail(), second.getEmail() + " " + first.getEmail());
            List<String> legacy = chatRoomRepository.legacyDirectCodes(first.getId(), second.getId(), names, PageRequest.of(0, 1));
            if (legacy.isEmpty()) return null;
            code = legacy.get(0);
        }
        return chatRoomRepository.findForUpdateByRoomId(code);
    }

    @Transactional(readOnly = true)
    public Map<String, ChatRoom> findByRoomIdIn(Set<String> roomIdList) {
        return chatRoomRepository.findByRoomIdIn(roomIdList).stream().collect(Collectors.toMap(ChatRoom::getRoomId, Function.identity()));
    }

    public void delete(String roomId) {
        chatRoomRepository.deleteByRoomId(roomId);
    }

    @Transactional
    public void updateLastTime(String roomId, LocalDateTime time) {
        ChatRoom room = chatRoomRepository.findByRoomId(roomId);

        room.setLastChatTime(time);
    }

    @Transactional
    public void updateLastMessage(String roomId, String message) {
        ChatRoom room = chatRoomRepository.findByRoomId(roomId);

        room.setLastMessage(message);
    }

    @Transactional
    public void addCount(Long id) {
        ChatRoom chatRoom = chatRoomRepository.findById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 채팅방입니다."
        ));

        chatRoom.addCount();
    }

    @Transactional
    public void subCount(Long id) {
        ChatRoom chatRoom = chatRoomRepository.findById(id).orElseThrow(() -> new BadCredentialsException(
                "존재하지 않는 채팅방입니다"
        ));

        chatRoom.subCount();
    }
}
