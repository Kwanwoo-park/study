package spring.study.notification.push;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.entity.ChatRoomMember;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.member.entity.Member;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.entity.PushDevice;
import spring.study.notification.entity.Status;
import spring.study.notification.service.PushDeviceService;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MobilePushDeliveryTest {
    private final PushDeviceService devices = mock();
    private final MobilePushTransport transport = mock();
    private final RefreshTokenService sessions = mock();
    private final RedisTemplate<String, String> redis = mock();
    private final ChatRoomService rooms = mock();
    private final ChatRoomMemberService participants = mock();
    private final ChatRoomMember membership = mock();
    private final Member member = mock();
    private final PushDelivery delivery = new PushDelivery(devices, transport, redis, rooms, participants, sessions);

    @BeforeEach
    void enablePush() {
        ValueOperations<String, String> values = mock();
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq("sending"), any(Duration.class))).thenReturn(true);
        when(member.getId()).thenReturn(8L);
        when(sessions.isSessionValid("session", 8L)).thenReturn(true);
        when(transport.enabled(any())).thenReturn(true);
    }

    private void joinRoom() {
        ChatRoom room = mock(ChatRoom.class);
        when(rooms.find("room")).thenReturn(room);
        when(participants.find(member, room)).thenReturn(membership);
    }

    @Test
    void callsHideDetailsAndRespectExpiryAndRoomSettings() throws Exception {
        joinRoom();
        when(member.isAudioCallEnabled()).thenReturn(true);
        when(member.isPushPreview()).thenReturn(true);
        PushDevice mac = new PushDevice("m", 8L, PushDevice.Platform.MACOS, "apns", "session");
        PushDevice ios = new PushDevice("i", 8L, PushDevice.Platform.IOS, "apns-ios", "session");
        PushDevice android = new PushDevice("a", 8L, PushDevice.Platform.ANDROID, "fcm", "session");
        when(devices.find(8L)).thenReturn(List.of(mac, ios, android));
        when(transport.send(any(PushDevice.class), anyLong(), anyString(), anyString(), anyString()))
                .thenReturn(MobilePushTransport.Outcome.SENT);
        Notification call = Notification.builder().id(11L).member(member).message("private")
                .readStatus(Status.UNREAD).notiGroup(Group.CALL).url("/chat/chatRoom?roomId=room&callId=c").build();
        call.changeUpdateTime(LocalDateTime.now().minusMinutes(1));
        delivery.deliver(call);
        call.changeUpdateTime(LocalDateTime.now());
        when(membership.isPushMuted()).thenReturn(true);
        delivery.deliver(call);
        verifyNoInteractions(devices);
        when(membership.isPushMuted()).thenReturn(false);
        delivery.deliver(call);
        verify(transport).send(mac, 11L, "Kwanwoo Chat", "전화가 왔습니다.", "KW_CALL");
        verify(transport).send(ios, 11L, "수신 전화", "앱에서 통화를 확인하세요.", "STUDY_CALL");
        verify(transport).send(android, 11L, "수신 전화", "앱에서 통화를 확인하세요.", "STUDY_CALL");
        verify(transport, never()).send(any(), anyLong(), anyString(), anyString());
    }

    @Test
    void dueAlertsHideTextAndPruneExpiredDevices() throws Exception {
        PushDevice device = new PushDevice("a", 8L, PushDevice.Platform.ANDROID, "fcm", "session");
        when(devices.find(8L)).thenReturn(List.of(device));
        when(transport.send(device, 10L, "오늘 마감하는 할 일", "앱에서 내용을 확인하세요."))
                .thenReturn(MobilePushTransport.Outcome.INVALID_DEVICE);

        Notification notification = Notification.builder().id(10L).member(member).message("개인 할 일")
                .readStatus(Status.UNREAD).notiGroup(Group.ADMIN).url("/todo").build();
        notification.changeUpdateTime(LocalDateTime.now());
        delivery.deliver(notification);
        verify(devices).discard(device);

        notification.setUrl("/studio#challenges/439ea1b3-9d72-487e-abfa-ec57af6ea4d9");
        when(transport.send(device, 10L, "챌린지 인증", "앱에서 내용을 확인하세요."))
                .thenReturn(MobilePushTransport.Outcome.SENT);
        delivery.deliver(notification);
        verify(transport).send(device, 10L, "챌린지 인증", "앱에서 내용을 확인하세요.");
        notification.setUrl("/admin/report");
        delivery.deliver(notification);
        notification.setUrl("/todo");
        when(sessions.isSessionValid("session", 8L)).thenReturn(false);
        delivery.deliver(notification);
        verify(transport, times(2)).send(any(), anyLong(), anyString(), anyString());
    }

    @Test
    void actionablePushHonorsQuietHoursRoomExceptionsAndMutedRooms() throws Exception {
        joinRoom();
        when(member.quietAt(any())).thenReturn(true);
        PushDevice ios = new PushDevice("i", 8L, PushDevice.Platform.IOS, "apns", "session").withActions(true);
        when(devices.find(8L)).thenReturn(List.of(ios));
        when(transport.send(ios, 11L, "새 채팅", "앱에서 내용을 확인하세요.", "STUDY_CHAT"))
                .thenReturn(MobilePushTransport.Outcome.SENT);
        Notification notification = Notification.builder().id(11L).member(member).message("비공개")
                .readStatus(Status.UNREAD).notiGroup(Group.CHAT).url("room").build();
        notification.changeUpdateTime(LocalDateTime.now());
        notification.setTargetId("m");
        delivery.deliver(notification);
        verifyNoInteractions(devices);
        when(membership.isBypassQuiet()).thenReturn(true);
        delivery.deliver(notification);
        when(membership.isPushMuted()).thenReturn(true);
        delivery.deliver(notification);
        verify(transport).send(ios, 11L, "새 채팅", "앱에서 내용을 확인하세요.", "STUDY_CHAT");
        PushDelivery.Summary result = delivery.summary(PushDevice.Platform.IOS);
        org.assertj.core.api.Assertions.assertThat(result.sent()).isOne();
        org.assertj.core.api.Assertions.assertThat(result.percent()).isEqualTo(100);
    }
}
