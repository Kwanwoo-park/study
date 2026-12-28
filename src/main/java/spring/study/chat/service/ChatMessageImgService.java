package spring.study.chat.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.dto.ChatMessageResponseDto;
import spring.study.chat.dto.ChatRoomImageResponse;
import spring.study.chat.dto.ChatRoomImagesResponse;
import spring.study.chat.entity.ChatMessageImg;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.repository.ChatMessageImgRepository;
import spring.study.common.dto.PageView;
import spring.study.member.entity.Member;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RequiredArgsConstructor
@Service
public class ChatMessageImgService {
    private final ChatMessageImgRepository messageImgRepository;

    @Transactional
    public ChatMessageImg save(ChatMessageImg messageImg) {
        return messageImgRepository.save(messageImg);
    }

    @Transactional
    public void saveAll(List<ChatMessageImg> list) {
        messageImgRepository.saveAll(list);
    }

    @Transactional(readOnly = true)
    public List<ChatMessageImg> findMessage(String messageId) {
        return messageImgRepository.findByMessageIdInOrderByIdAsc(List.of(messageId));
    }

    @Transactional(readOnly = true)
    public Map<String, List<ChatMessageImg>> imagesByMessage(List<ChatMessageResponseDto> messages) {
        // Preserve empty lists for image messages whose attachments are no longer available.
        Map<String, List<ChatMessageImg>> images = new LinkedHashMap<>();
        for (ChatMessageResponseDto message : messages) {
            if (message.hasVisibleImages()) images.put(message.getId(), new ArrayList<>());
        }
        if (images.isEmpty()) return images;
        for (ChatMessageImg image : messageImgRepository.findByMessageIdInOrderByIdAsc(images.keySet())) {
            images.get(image.getMessageId()).add(image);
        }
        return images;
    }

    @Transactional(readOnly = true)
    public ChatRoomImagesResponse images(ChatRoom room, Member viewer, Long cursor) {
        if (cursor != null && cursor <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "올바른 사진 조회 위치를 입력해 주세요");
        }

        Slice<ChatRoomImageResponse> page = messageImgRepository.findVisibleRoomImages(room, viewer, cursor, PageRequest.of(0, 24));
        return new ChatRoomImagesResponse(page.getContent(), PageView.nextBeforeId(page, ChatRoomImageResponse::id));
    }

    public void deleteMessage(String messageId) {
        messageImgRepository.deleteByMessageId(messageId);
    }
}
