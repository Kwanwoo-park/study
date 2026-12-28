package spring.study.notification.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import spring.study.member.service.MemberService;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.service.ChatRoomService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.notification.dto.NotificationRealtimeEvent;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.PushDevice;
import spring.study.notification.service.NotificationService;
import spring.study.notification.service.PushDeviceService;

import java.util.Objects;
import java.util.UUID;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MobilePushApiFacade {
    private final PushDeviceService devices;
    private final spring.study.notification.push.MobilePushTransport transport;
    private final NotificationService notifications;
    private final MemberService members;
    private final ChatRoomService rooms;
    private final ChatRoomMemberService participants;

    public ResponseEntity<?> preview(Member member, Boolean enabled) {
        boolean value = enabled == null ? members.findMember(member.getEmail()).isPushPreview()
                : members.updatePushPreview(member.getId(), enabled);
        return ApiResponses.ok(Map.of("enabled", value));
    }

    public ResponseEntity<?> mute(Member member, String roomId, Boolean enabled) {
        ChatRoom room = rooms.find(roomId);
        if (room == null) throw new ResourceNotFoundException("채팅방을 찾을 수 없습니다");
        ChatRoomMember participant = participants.find(member, room);
        if (participant == null) throw new ResourceNotFoundException("채팅방을 찾을 수 없습니다");
        boolean value = enabled == null ? participant.isPushMuted() : participants.updatePushMute(member, room, enabled);
        return ApiResponses.ok(Map.of("enabled", value));
    }

    public ResponseEntity<?> register(UUID id, Member member, Device request, String sessionId) {
        if (request.platform() == PushDevice.Platform.MACOS && !transport.enabled(request.platform())) {
            return ApiResponses.status(HttpStatus.SERVICE_UNAVAILABLE, Map.of("message", "서버의 Mac 푸시 설정이 필요합니다."));
        }
        devices.register(id, member.getId(), request.platform(), request.token(), sessionId, request.actions());
        return ResponseEntity.noContent().build();
    }

    public ResponseEntity<?> unregister(UUID id, Member member) {
        devices.unregister(id, member.getId());
        return ResponseEntity.noContent().build();
    }

    public ResponseEntity<?> open(Long id, Member member) {
        Notification notification = notifications.findForDelivery(id);
        if (notification == null || notification.getMember() == null
                || !Objects.equals(notification.getMember().getId(), member.getId())) return ResponseEntity.notFound().build();
        return ApiResponses.object(NotificationRealtimeEvent.from(notification));
    }

    public record Device(PushDevice.Platform platform, String token, boolean actions) {}
    public record Preference(boolean enabled) {}
}
