package spring.study.chat.facade;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;
import spring.study.chat.client.CallLedger;
import spring.study.chat.domain.AudioCall;
import spring.study.chat.domain.AudioCallMutation;
import spring.study.chat.domain.AudioCallParticipant;
import spring.study.chat.domain.AudioCallParticipantStatus;
import spring.study.chat.domain.AudioCallState;
import spring.study.chat.dto.AudioCallPreferenceRequest;
import spring.study.chat.dto.AudioCallSignalRequest;
import spring.study.chat.dto.AudioCallSignalResponse;
import spring.study.chat.dto.AudioCallSignalType;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.service.AudioCallSignalingService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.chat.service.IceServerService;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
@Slf4j
public class AudioCallApiFacade {
    private static final String AUDIO_QUEUE = "/queue/audio-call";

    private static final Set<AudioCallSignalType> SERVER_EVENTS = Set.of(
            AudioCallSignalType.DISCONNECTED, AudioCallSignalType.ADMIN_TERMINATED,
            AudioCallSignalType.RESUMED, AudioCallSignalType.ACCEPTED,
            AudioCallSignalType.PARTICIPANT_LEFT, AudioCallSignalType.PARTICIPANT_REJECTED);

    @Autowired
    private CallLedger ledger;
    private final AudioCallSignalingService signaling;
    private final MemberService memberService;
    private final ChatRoomService roomService;
    private final ChatRoomMemberService roomMemberService;
    private final IceServerService iceServerService;
    private final SimpMessagingTemplate messagingTemplate;
    private final NotificationService notificationService;

    public void signal(String email, String sessionId, AudioCallSignalRequest signal) {
        try {
            validateRequest(signal, sessionId);

            if (signal.type() == AudioCallSignalType.CALL) {
                startCall(email, sessionId, signal);
            } else {
                handleSignal(signaling.requireCall(signal, email), email, sessionId, signal);
            }
        } catch (IllegalArgumentException | IllegalStateException exception) {
            forward(email, sessionId, AudioCallSignalResponse.error(signal, exception.getMessage()));
        }
    }

    private void handleSignal(AudioCall call, String email, String sessionId, AudioCallSignalRequest signal) {
        switch (signal.type()) {
            case JOIN, TAKEOVER -> enter(call, email, sessionId, signal);
            case MEDIA -> shareMediaState(call, email, sessionId, signal.sdp());
            case ACCEPT -> accept(call, email, sessionId, signal);
            case REJECT -> reject(call, email);
            case OFFER, ANSWER, ICE_CANDIDATE -> forwardPeerSignal(call, email, sessionId, signal);
            case HANGUP -> hangup(call, email, sessionId);
            case RESUME -> {
                AudioCall resumed = signaling.resume(call, email, sessionId, signal.resumeKey());
                forward(email, sessionId, AudioCallSignalResponse.resumed(resumed));
                if (ledger != null) ledger.refresh(call, memberService.findMember(email), true);
            }
            case KEEP_ALIVE -> {
                signaling.keepAlive(call, email, sessionId);
                if (ledger != null) ledger.refresh(call, memberService.findMember(email), false);
            }
            default -> throw new IllegalArgumentException("잘못된 통화 요청입니다.");
        }
    }

    private void shareMediaState(AudioCall call, String email, String sessionId, String state) {
        if (!call.ownsSession(email, sessionId) || state == null || !state.matches("[01]{3}")) {
            throw new IllegalArgumentException("미디어 상태 오류");
        }
        sendToJoined(call, email, AudioCallSignalResponse.media(call, email, state));
    }

    public void handleDisconnect(String memberEmail, String sessionId) {
        if (signaling.canResume(memberEmail, sessionId)) {
            CompletableFuture.delayedExecutor(10, TimeUnit.SECONDS)
                    .execute(() -> leaveDisconnected(memberEmail, sessionId));
        } else {
            leaveDisconnected(memberEmail, sessionId);
        }
    }

    private void leaveDisconnected(String memberEmail, String sessionId) {
        signaling.handleDisconnect(memberEmail, sessionId).ifPresent(result -> {
            AudioCall call = result.call();
            recordDeparture(call, memberEmail, result.callEnded(), "DISCONNECTED");
            AudioCallSignalResponse response = result.callEnded()
                    ? AudioCallSignalResponse.disconnected(call, memberEmail)
                    : AudioCallSignalResponse.participantEvent(call, AudioCallSignalType.PARTICIPANT_LEFT, memberEmail, call.nameOf(memberEmail));

            notifyDeparture(call, result, memberEmail, response);
        });
    }

    public void forceTerminate(String callId) {
        AudioCall call = signaling.forceTerminate(callId);
        recordDeparture(call, null, true, "ENDED");

        closeCallAlerts(call);
        sendToAvailable(call, null, AudioCallSignalResponse.adminTerminated(call));
    }

    public ResponseEntity<?> forceEndAsAdmin(String callId) {
        forceTerminate(callId);
        return ApiResponses.ok(Map.of("result", 1L, "message", "통화를 강제로 종료했습니다"));
    }

    public ResponseEntity<?> iceServers(Member member) {
        return ApiResponses.ok(Map.of("iceServers", iceServerService.createIceServers(member)));
    }

    public ResponseEntity<?> preference(Member member) {
        return ApiResponses.ok(Map.of(
                "result", 1L,
                "enabled", member.isAudioCallEnabled()
        ));
    }

    public ResponseEntity<?> updatePreference(AudioCallPreferenceRequest preference, Member member) {
        if (preference == null || preference.enabled() == null) {
            return ApiResponses.badRequest(Map.of(
                    "result", -1L,
                    "message", "통화 알림 설정을 선택해 주세요"
            ));
        }

        boolean enabled = preference.enabled();
        Member currentMember = memberService.findMember(member.getEmail());
        memberService.updateAudioCallEnabled(currentMember.getId(), enabled);

        if (!enabled)
            signaling.findIncomingCall(member.getEmail(), null).ifPresent(call -> reject(call, member.getEmail()));

        return ApiResponses.ok(Map.of(
                "result", 1L,
                "enabled", enabled,
                "message", enabled ? "통화 알림을 허용했습니다" : "통화 알림을 미허용으로 설정했습니다"
        ));
    }

    public ResponseEntity<ApiResponses.Payload<AudioCallSignalResponse>> incoming(String roomId, Member member) {
        if (!memberService.findMember(member.getEmail()).isAudioCallEnabled())
            return ResponseEntity.noContent().build();

        return signaling.findIncomingCall(member.getEmail(), roomId)
                .map(AudioCallSignalResponse::incoming)
                .map(ApiResponses::object)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    public ResponseEntity<?> reject(String callId, Member member) {
        AudioCall call = signaling.requireInvitedCall(callId, member.getEmail());

        reject(call, member.getEmail());

        return ApiResponses.ok(Map.of("result", 1L));
    }

    private void startCall(String email, String sessionId, AudioCallSignalRequest request) {
        Member sender = memberService.findMember(email);
        ChatRoom room = roomService.find(request.roomId());
        if (room == null)
            throw new IllegalArgumentException("채팅방이 존재하지 않습니다.");
        if (!roomMemberService.exist(sender, room))
            throw new IllegalArgumentException("채팅방 참여자만 통화할 수 있습니다.");

        List<Member> receivers = availableReceivers(sender, room);
        AudioCall call = ringingCall(sender, receivers, room, sessionId, request);
        signaling.startCall(call);
        try {
            if (ledger != null) ledger.start(call, sender, receivers);
        } catch (RuntimeException failure) {
            signaling.forceTerminate(call.callId());
            throw new IllegalStateException("통화를 시작할 수 없습니다.");
        }

        AudioCallSignalResponse incoming = AudioCallSignalResponse.incoming(call);
        for (AudioCallParticipant participant : call.invitedParticipants()) {
            forward(participant.email(), null, incoming);
        }
        notifyInvitees(call, receivers, call.initiatorName());
    }

    private List<Member> availableReceivers(Member sender, ChatRoom room) {
        List<ChatRoomMember> roomMembers = roomMemberService.find(room);

        if (roomMembers.size() < 2)
            throw new BusinessStateException("통화할 채팅방 참여자가 없습니다.");

        if (signaling.findByMember(sender.getEmail()).isPresent())
            throw new BusinessStateException("현재 다른 통화가 진행 중입니다.");

        List<Member> receivers = roomMembers.stream()
                .map(ChatRoomMember::getMember)
                .filter(candidate -> !candidate.getEmail().equals(sender.getEmail()))
                .filter(Member::isAudioCallEnabled)
                .filter(candidate -> signaling.findByMember(candidate.getEmail()).isEmpty())
                .toList();
        if (receivers.isEmpty()) {
            throw new BusinessStateException(roomMembers.size() == 2
                    ? "상대방이 통화 알림을 허용하지 않았거나 다른 통화 중입니다."
                    : "통화에 참여할 수 있는 회원이 없습니다.");
        }
        return receivers;
    }

    private AudioCall ringingCall(Member sender, List<Member> receivers, ChatRoom room, String sessionId,
                                   AudioCallSignalRequest request) {
        String callerName = sender.displayName();
        List<AudioCallParticipant> participants = new ArrayList<>(receivers.size() + 1);
        participants.add(new AudioCallParticipant(sender.getEmail(), callerName, sessionId, AudioCallParticipantStatus.JOINED,
                AudioCallSignalingService.digest(request.resumeKey())));
        for (Member receiver : receivers) {
            participants.add(new AudioCallParticipant(receiver.getEmail(), receiver.displayName(), null, AudioCallParticipantStatus.INVITED));
        }

        String callId = request.callId() == null || request.callId().isBlank() ? UUID.randomUUID().toString() : request.callId();
        if (!callId.matches("[0-9a-zA-Z_-]{1,128}"))
            throw new IllegalArgumentException("통화 ID 오류");

        return new AudioCall(callId, room.getRoomId(), sender.getEmail(), callerName,
                participants, AudioCallState.RINGING, request.video());
    }

    private void enter(AudioCall call, String email, String session, AudioCallSignalRequest request) {
        Member member = memberService.findMember(email);
        AudioCallParticipant seat = call.participant(email).orElseThrow();
        boolean transfer = request.type() == AudioCallSignalType.TAKEOVER;
        boolean joined = seat.status() == AudioCallParticipantStatus.JOINED;
        if (!roomMemberService.exist(member, roomService.find(call.roomId()))
                || !call.video().equals(Boolean.TRUE.equals(request.video())) || transfer != joined) {
            throw new IllegalArgumentException("통화 상태를 다시 확인해 주세요.");
        }

        AudioCall updated = signaling.enter(call, email, session, request.resumeKey(), transfer ? seat.sessionId() : null);
        if (ledger != null) ledger.answer(updated, member, transfer);
        closeCallAlert(call, email);

        if (transfer) {
            forward(email, seat.sessionId(), AudioCallSignalResponse.participantEvent(
                    call, AudioCallSignalType.TRANSFERRED, email, member.displayName()));
        }
        forward(email, session, AudioCallSignalResponse.accepted(updated));
        AudioCallSignalType event = transfer ? AudioCallSignalType.REPLACED : AudioCallSignalType.REJOIN;
        sendToJoined(updated, email, AudioCallSignalResponse.participantEvent(updated, event, email, member.displayName()));
    }

    private void accept(AudioCall call, String senderEmail, String sessionId, AudioCallSignalRequest request) {
        if (!call.video().equals(Boolean.TRUE.equals(request.video())))
            throw new IllegalArgumentException("채팅방을 새로고침한 뒤 통화를 받아 주세요.");

        AudioCall updated = signaling.accept(call, senderEmail, sessionId, request.resumeKey());
        closeCallAlert(call, senderEmail);

        if (ledger != null) ledger.answer(updated, memberService.findMember(senderEmail), false);
        AudioCallSignalResponse accepted = AudioCallSignalResponse.from(request, updated, senderEmail);
        sendToJoined(updated, senderEmail, accepted);
        forward(senderEmail, sessionId, AudioCallSignalResponse.accepted(updated));
    }

    private void reject(AudioCall call, String senderEmail) {
        AudioCallMutation result = signaling.reject(call, senderEmail);
        recordDeparture(call, senderEmail, result.callEnded(), "REJECTED");
        closeCallAlert(call, senderEmail);

        AudioCallSignalType type = result.callEnded()
                ? AudioCallSignalType.REJECT
                : AudioCallSignalType.PARTICIPANT_REJECTED;
        AudioCallSignalResponse response = AudioCallSignalResponse.participantEvent(call, type, senderEmail, call.nameOf(senderEmail));
        sendToJoined(result.call(), senderEmail, response);
    }

    private void forwardPeerSignal(AudioCall call, String senderEmail, String sessionId, AudioCallSignalRequest request) {
        AudioCallParticipant target = signaling.requireTargetPeer(call, senderEmail, sessionId, request.targetEmail());
        forward(target.email(), target.sessionId(), AudioCallSignalResponse.from(request, call, senderEmail));
    }

    private void hangup(AudioCall call, String senderEmail, String sessionId) {
        AudioCallParticipant participant = call.participant(senderEmail).orElseThrow(() -> new BusinessStateException("통화 참여자가 아닙니다."));

        if (participant.status() == AudioCallParticipantStatus.INVITED) {
            reject(call, senderEmail);
            return;
        }

        AudioCallMutation result = signaling.leave(call, senderEmail, sessionId);
        recordDeparture(call, senderEmail, result.callEnded(),
                call.state() == AudioCallState.RINGING ? "CANCELED" : "ENDED");
        AudioCallSignalType type = result.callEnded()
                ? AudioCallSignalType.HANGUP
                : AudioCallSignalType.PARTICIPANT_LEFT;
        AudioCallSignalResponse response = AudioCallSignalResponse.participantEvent(call, type, senderEmail, call.nameOf(senderEmail));

        notifyDeparture(call, result, senderEmail, response);
    }

    private void notifyDeparture(AudioCall call, AudioCallMutation result, String senderEmail,
                                 AudioCallSignalResponse response) {
        if (result.callEnded()) {
            closeCallAlerts(call);
            sendToAvailable(result.call(), senderEmail, response);
        } else {
            sendToJoined(result.call(), senderEmail, response);
        }
    }

    private void recordDeparture(AudioCall call, String email, boolean ended, String reason) {
        if (ledger == null) return;
        try {
            ledger.leave(call, email == null ? null : memberService.findMember(email), ended, reason);
        } catch (RuntimeException failure) {
            // Redis has already applied the departure. Keep sending the end signal.
            // The expiry job retries calls left open by a rolled-back transaction.
            log.warn("통화 종료 기록 저장 실패", failure);
        }
    }

    private void notifyInvitees(AudioCall call, List<Member> receiverList, String callerName) {
        Member errorReceiver = null;
        try {
            for (Member receiver : receiverList) {
                errorReceiver = receiver;
                notificationService.createNotification(
                        receiver,
                        callerName + (call.video() ? "님이 영상 통화를 요청했습니다." : "님이 그룹 음성 통화를 요청했습니다."),
                        Group.CALL,
                        callNotificationUrl(call)
                );
            }
        } catch (RuntimeException exception) {
            log.warn("통화 수신 알림 저장 실패: callId={}, receiver={}", call.callId(), errorReceiver.getEmail(), exception);
        }
    }

    private void closeCallAlert(AudioCall call, String receiverEmail) {
        try {
            Member receiver = memberService.findMember(receiverEmail);
            notificationService.closeRealtime(receiver, Group.CALL, callNotificationUrl(call));
        } catch (RuntimeException exception) {
            log.warn("통화 수신 알림 종료 실패: callId={}, receiver={}", call.callId(), receiverEmail, exception);
        }
    }

    private void closeCallAlerts(AudioCall call) {
        call.invitedParticipants().forEach(participant -> closeCallAlert(call, participant.email()));
    }

    private String callNotificationUrl(AudioCall call) {
        return UriComponentsBuilder.fromPath("/chat/chatRoom")
                .queryParam("roomId", call.roomId())
                .queryParam("callId", call.callId())
                .build()
                .encode()
                .toUriString();
    }

    private void validateRequest(AudioCallSignalRequest request, String sessionId) {
        if (request == null || request.type() == null || SERVER_EVENTS.contains(request.type())
                || request.roomId() == null || request.roomId().isBlank()
                || sessionId == null || sessionId.isBlank())
            throw new IllegalArgumentException("잘못된 통화 요청입니다.");

        if (request.type() != AudioCallSignalType.CALL && (request.callId() == null || request.callId().isBlank()))
            throw new IllegalArgumentException("통화 ID가 필요합니다.");
    }

    private void sendToJoined(AudioCall call, String excludedEmail, AudioCallSignalResponse response) {
        call.joinedParticipants().stream()
                .filter(participant -> excludedEmail == null || !excludedEmail.equals(participant.email()))
                .forEach(participant -> forward(participant.email(), participant.sessionId(), response));
    }

    private void sendToAvailable(AudioCall call, String excludedEmail, AudioCallSignalResponse response) {
        call.participants().stream()
                .filter(AudioCallParticipant::isAvailable)
                .filter(participant -> excludedEmail == null || !excludedEmail.equals(participant.email()))
                .forEach(participant -> forward(participant.email(), participant.sessionId(), response));
    }

    private void forward(String email, String sessionId, AudioCallSignalResponse response) {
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
