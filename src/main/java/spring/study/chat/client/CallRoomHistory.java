package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.dto.ChatMessageRequestDto;
import spring.study.chat.entity.ChatMessage;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.MessageType;
import spring.study.chat.repository.ChatMessageRepository;
import spring.study.chat.repository.ChatRoomRepository;
import spring.study.kafka.component.MessageProducer;
import spring.study.member.entity.Member;
import spring.study.member.repository.MemberRepository;

import java.util.Locale;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CallRoomHistory {
    private final ChatRoomRepository rooms;
    private final MemberRepository members;
    private final ChatMessageRepository messages;
    private final MessageProducer producer;
    private final ChatChanges changes;

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(CallLedger.Finished call) {
        ChatRoom room = rooms.findForUpdateByRoomId(call.roomId());
        if (room == null) return;
        Member caller = members.findById(call.callerId()).orElse(null);
        if (caller == null) return;

        String summary = (call.video() ? "영상 통화" : "음성 통화") + " · " + duration(call);
        ChatMessage saved = messages.save(ChatMessage.builder()
                .id(UUID.randomUUID().toString()).type(MessageType.CALL)
                .room(room).member(caller).message(summary).build());
        room.setLastMessage(summary);
        room.setLastChatTime(saved.getRegisterTime());

        // Ringing already has its own notification. Only sync the conversation here.
        producer.sendMessage(ChatMessageRequestDto.builder()
                .id(saved.getId()).type(MessageType.CALL).roomId(call.roomId())
                .email(caller.getEmail()).message(summary).registerTime(saved.getRegisterTime()).build());
        changes.room(room, caller, "POSTED", saved.getId());
    }

    private String duration(CallLedger.Finished call) {
        if (call.answeredAt() == null) return "응답 없음";
        long seconds = Math.max(0, call.endedAt() - call.answeredAt()) / 1000;
        String minutes = String.format(Locale.ROOT, "%02d:%02d", seconds / 60 % 60, seconds % 60);
        return seconds < 3600 ? minutes : seconds / 3600 + ":" + minutes;
    }
}
