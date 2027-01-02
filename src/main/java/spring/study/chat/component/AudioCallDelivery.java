package spring.study.chat.component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import spring.study.chat.domain.AudioCall;
import spring.study.chat.domain.AudioCallParticipant;
import spring.study.chat.dto.AudioCallSignalResponse;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class AudioCallDelivery {
    private static final String AUDIO_QUEUE = "/queue/audio-call";
    private final MemberService memberService;
    private final SimpMessagingTemplate messagingTemplate;
    private final NotificationService notificationService;

    public void invite(AudioCall call, List<Member> receivers) {
        AudioCallSignalResponse incoming = AudioCallSignalResponse.incoming(call);
        for (AudioCallParticipant participant : call.invitedParticipants()) {
            forward(participant.email(), null, incoming);
        }
        String message = call.initiatorName() + (call.video() ? "님이 영상 통화를 요청했습니다." : "님이 그룹 음성 통화를 요청했습니다.");
        for (Member receiver : receivers) {
            try {
                notificationService.createNotification(receiver, message, Group.CALL, callNotificationUrl(call));
            } catch (RuntimeException failure) {
                log.warn("통화 수신 알림 저장 실패: callId={}, receiver={}", call.callId(), receiver.getEmail(), failure);
                break;
            }
        }
    }

    public void closeCallAlert(AudioCall call, String receiverEmail) {
        try {
            Member receiver = memberService.findMember(receiverEmail);
            notificationService.closeRealtime(receiver, Group.CALL, callNotificationUrl(call));
        } catch (RuntimeException exception) {
            log.warn("통화 수신 알림 종료 실패: callId={}, receiver={}", call.callId(), receiverEmail, exception);
        }
    }

    public void end(AudioCall original, AudioCall updated, String excludedEmail, AudioCallSignalResponse response) {
        original.invitedParticipants().forEach(participant -> closeCallAlert(original, participant.email()));
        send(updated.participants(), excludedEmail, response);
    }

    private String callNotificationUrl(AudioCall call) {
        return UriComponentsBuilder.fromPath("/chat/chatRoom")
                .queryParam("roomId", call.roomId())
                .queryParam("callId", call.callId())
                .build()
                .encode()
                .toUriString();
    }

    public void sendToJoined(AudioCall call, String excludedEmail, AudioCallSignalResponse response) {
        send(call.joinedParticipants(), excludedEmail, response);
    }

    private void send(List<AudioCallParticipant> participants, String excludedEmail, AudioCallSignalResponse response) {
        for (AudioCallParticipant participant : participants) {
            if (!participant.isAvailable() || excludedEmail != null && excludedEmail.equals(participant.email())) continue;
            forward(participant.email(), participant.sessionId(), response);
        }
    }

    public void forward(String email, String sessionId, AudioCallSignalResponse response) {
        if (sessionId == null || sessionId.isBlank()) {
            messagingTemplate.convertAndSendToUser(email, AUDIO_QUEUE, response);
            return;
        }

        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId(sessionId);
        headers.setLeaveMutable(true);
        messagingTemplate.convertAndSendToUser(email, AUDIO_QUEUE, response, headers.getMessageHeaders());
    }
}
