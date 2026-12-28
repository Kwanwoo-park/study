package spring.study.notification.push;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.PushDevice;
import spring.study.notification.entity.Status;
import spring.study.notification.service.PushDeviceService;
import spring.study.jwt.service.RefreshTokenService;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.LongAdder;

@Component
@RequiredArgsConstructor
@Slf4j
public class PushDelivery {
    @org.springframework.beans.factory.annotation.Autowired
    private spring.study.chat.client.ChatDevices chatDevices;

    private final PushDeviceService devices;
    private final MobilePushTransport transport;
    private final RedisTemplate<String, String> redisTemplate;
    private final ChatRoomService rooms;
    private final ChatRoomMemberService participants;
    private final RefreshTokenService sessions;

    private final java.util.concurrent.ConcurrentMap<String, java.util.concurrent.atomic.LongAdder> attempts =
            new java.util.concurrent.ConcurrentHashMap<>();

    public record Summary(String platform, long sent, long retry, long rejected, long invalid, long percent) {}

    public Summary summary(PushDevice.Platform platform) {
        long sent = count(platform, MobilePushTransport.Outcome.SENT);
        long retry = count(platform, MobilePushTransport.Outcome.RETRY);
        long rejected = count(platform, MobilePushTransport.Outcome.REJECTED);
        long invalid = count(platform, MobilePushTransport.Outcome.INVALID_DEVICE);
        long total = sent + retry + rejected + invalid;
        return new Summary(platform.name(), sent, retry, rejected, invalid, total == 0 ? 0 : Math.round(100.0 * sent / total));
    }

    private long count(PushDevice.Platform platform, MobilePushTransport.Outcome outcome) {
        LongAdder counter = attempts.get(platform + "/" + outcome);
        return counter == null ? 0L : counter.sum();
    }

    public void deliver(Notification notification) {
        if (!transport.enabled(PushDevice.Platform.ANDROID) && !transport.enabled(PushDevice.Platform.IOS)
                && !transport.enabled(PushDevice.Platform.MACOS)) return;
        boolean call = notification.getNotiGroup() == Group.CALL;
        boolean chat = notification.getNotiGroup() == Group.CHAT;
        boolean meeting = notification.getNotiGroup() == Group.MEETING;
        boolean assignment = notification.getNotiGroup() == Group.TASK;
        boolean inRoom = call || chat || meeting || assignment;
        boolean todo = notification.getNotiGroup() == Group.ADMIN && "/todo".equals(notification.getUrl());
        boolean challenge = notification.getNotiGroup() == Group.ADMIN && notification.getUrl() != null
                && notification.getUrl().matches("/studio#challenges/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
        if ((!inRoom && !todo && !challenge) || notification.getReadStatus() != Status.UNREAD
                || notification.getUpdateTime() == null || notification.getUpdateTime().isBefore(LocalDateTime.now().minusHours(1))) return;
        Member member = notification.getMember();
        if (member == null || member.isAccessBlocked()) return;

        String roomId = notification.getUrl();
        if (call) {
            if (!member.isAudioCallEnabled() || roomId == null || !roomId.startsWith("/chat/chatRoom?")
                    || notification.getUpdateTime().isBefore(LocalDateTime.now().minusSeconds(30))) return;
            MultiValueMap<String, String> params = org.springframework.web.util.UriComponentsBuilder.fromUriString(
                    roomId).build().getQueryParams();
            roomId = params.getFirst("roomId");
            if (roomId == null || roomId.isBlank() || params.getFirst("callId") == null) return;
        }

        boolean quiet = member.quietAt(spring.study.common.time.ServiceTime.now().toLocalTime());
        if (inRoom) {
            ChatRoom room = rooms.find(roomId);
            ChatRoomMember participant = room == null ? null : participants.find(member, room);
            if (participant == null || participant.isPushMuted() || (quiet && !participant.isBypassQuiet())) return;
        } else if (quiet) return;
        String title = meeting ? "모임 일정" : assignment ? "그룹 할 일" : chat ? "새 채팅" :
                challenge ? "챌린지 인증" : "오늘 마감하는 할 일";
        String body = member.isPushPreview() ? notification.getMessage() : "앱에서 내용을 확인하세요.";
        Long badge=null;
        for (PushDevice device : devices.find(member.getId())) {
            // Desktop uses its own APNs topic and only subscribes to calls and chats.
            boolean mac = device.getPlatform() == PushDevice.Platform.MACOS;
            if (mac && !call && !chat) continue;
            if (chatDevices != null && (call || chat) && !chatDevices.permits(member.getId(),device.getSessionId(),call)) continue;
            if (transport.enabled(device.getPlatform()) && sessions.isSessionValid(device.getSessionId(), member.getId())) {
                if (chat && badge==null && chatDevices!=null)
                    badge=participants.directory(member).stream().mapToLong(spring.study.chat.dto.ChatRoomRow::unreadCount).sum();
                send(notification, device, title, body, badge);
            }
        }
    }

    private void send(Notification notification, PushDevice device, String title, String body, Long badge) {
        String key = "notification:push:" + notification.getId() + ":" + notification.getUpdateTime() + ":" + device.getId();
        if (!Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key, "sending", Duration.ofSeconds(30)))) return;
        MobilePushTransport.Outcome result;
        try {
            if (badge!=null && device.getPlatform()==PushDevice.Platform.MACOS) {
                result = transport.send(device,notification.getId(),"Kwanwoo Chat","새 메시지가 있습니다.","KW_CHAT",badge);
            } else if (badge!=null && device.isSupportsActions() && notification.getTargetId()!=null) {
                result = transport.send(device,notification.getId(),title,body,"STUDY_CHAT",badge);
            } else if (device.getPlatform() == PushDevice.Platform.MACOS) {
                boolean call = notification.getNotiGroup() == Group.CALL;
                result = transport.send(device, notification.getId(), "Kwanwoo Chat",
                        call ? "전화가 왔습니다." : "새 메시지가 있습니다.", call ? "KW_CALL" : "KW_CHAT");
            } else if (notification.getNotiGroup() == Group.CALL) {
                result = transport.send(device, notification.getId(), "수신 전화", "앱에서 통화를 확인하세요.", "STUDY_CALL");
            } else if ((notification.getNotiGroup() == Group.CHAT || (notification.getNotiGroup() == Group.ADMIN && "/todo".equals(notification.getUrl()))) && device.isSupportsActions() && notification.getTargetId() != null) {
                String category = notification.getNotiGroup() == Group.CHAT ? "STUDY_CHAT" : "STUDY_TODO";
                result = transport.send(device, notification.getId(), title, body, category);
            } else result = transport.send(device, notification.getId(), title, body);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            result = MobilePushTransport.Outcome.RETRY;
        } catch (IOException failure) {
            result = MobilePushTransport.Outcome.RETRY;
        } catch (GeneralSecurityException | IllegalArgumentException failure) {
            result = MobilePushTransport.Outcome.REJECTED;
        }

        attempts.computeIfAbsent(device.getPlatform() + "/" + result, ignored -> new java.util.concurrent.atomic.LongAdder()).increment();
        if (result == MobilePushTransport.Outcome.RETRY) {
            redisTemplate.delete(key);
            throw new IllegalStateException("Push provider temporarily unavailable");
        }

        redisTemplate.opsForValue().set(key, "processed", Duration.ofDays(1));
        if (result == MobilePushTransport.Outcome.INVALID_DEVICE) devices.discard(device);
        if (result == MobilePushTransport.Outcome.REJECTED) {
            log.warn("Push provider rejected delivery (platform={}, notificationId={})", device.getPlatform(), notification.getId());
        }
    }
}
