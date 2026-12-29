package spring.study.chat.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import spring.study.chat.client.ChatChanges;
import spring.study.chat.dto.ChatMessageEventDto;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomService;
import spring.study.member.entity.Member;

/** Keep room previews and all devices in sync for both direct edits and report decisions. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ChatMessageUpdates {
    private final ChatMessageService messages;
    private final ChatRoomService rooms;
    private final ChatChanges changes;
    private final SimpMessagingTemplate socket;

    public ChatMessageEventDto deleteForAll(ChatMessage message, Member actor) {
        messages.deleteForAll(message, actor);
        return publish(message.getRoom(), actor, ChatMessageEventDto.deletedForAll(message));
    }

    public ChatMessageEventDto edited(ChatMessage message, Member actor) {
        return publish(message.getRoom(), actor, ChatMessageEventDto.updated(message));
    }

    private ChatMessageEventDto publish(ChatRoom room, Member actor, ChatMessageEventDto event) {
        messages.findLatestVisible(room).ifPresentOrElse(latest -> {
            rooms.updateLastMessage(room.getRoomId(), latest.getMessage());
            rooms.updateLastTime(room.getRoomId(), latest.getRegisterTime());
        }, () -> rooms.updateLastMessage(room.getRoomId(), ""));
        changes.room(room, actor, event.action(), event.id());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { broadcast(event); }
            });
        } else {
            broadcast(event);
        }
        return event;
    }

    private void broadcast(ChatMessageEventDto event) {
        try {
            socket.convertAndSend("/sub/chat/room/" + event.roomId(), event);
        } catch (RuntimeException failure) {
            log.warn("Chat update delivery deferred to sync, action={}", event.action());
        }
    }
}
