package spring.study.notification.push;

import org.junit.jupiter.api.Test;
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
    @Test
    @SuppressWarnings("unchecked")
    void callsHideDetailsAndRespectExpiryAndRoomSettings() throws Exception {
        var devices = mock(PushDeviceService.class);
        var transport = mock(MobilePushTransport.class);
        var sessions = mock(RefreshTokenService.class);
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq("sending"), any(Duration.class))).thenReturn(true);
        var rooms = mock(ChatRoomService.class);
        var participants = mock(ChatRoomMemberService.class);
        var room = mock(spring.study.chat.entity.ChatRoom.class);
        var membership = mock(spring.study.chat.entity.ChatRoomMember.class);
        var member = mock(Member.class);
        when(member.getId()).thenReturn(8L);
        when(member.isAudioCallEnabled()).thenReturn(true);
        when(member.isPushPreview()).thenReturn(true);
        when(rooms.find("room")).thenReturn(room);
        when(participants.find(member, room)).thenReturn(membership);
        var mac = new PushDevice("m", 8L, PushDevice.Platform.MACOS, "apns", "session");
        var ios = new PushDevice("i", 8L, PushDevice.Platform.IOS, "apns-ios", "session");
        var android = new PushDevice("a", 8L, PushDevice.Platform.ANDROID, "fcm", "session");
        when(devices.find(8L)).thenReturn(List.of(mac, ios, android));
        when(sessions.isSessionValid("session", 8L)).thenReturn(true);
        when(transport.enabled(any())).thenReturn(true);
        when(transport.send(any(PushDevice.class), anyLong(), anyString(), anyString(), anyString()))
                .thenReturn(MobilePushTransport.Outcome.SENT);
        var delivery = new PushDelivery(devices, transport, redis, rooms, participants, sessions);
        var call = Notification.builder().id(11L).member(member).message("private")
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
    @SuppressWarnings("unchecked")
    void dueAlertsHideTextAndPruneExpiredDevices() throws Exception {
        var devices = mock(PushDeviceService.class);
        var transport = mock(MobilePushTransport.class);
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq("sending"), any(Duration.class))).thenReturn(true);
        var sessions = mock(RefreshTokenService.class);
        when(sessions.isSessionValid(null, 5L)).thenReturn(true);
        var delivery = new PushDelivery(devices, transport, redis, mock(ChatRoomService.class), mock(ChatRoomMemberService.class), sessions);

        var member = mock(Member.class);
        when(member.getId()).thenReturn(5L);
        var device = new PushDevice("device-id", 5L, PushDevice.Platform.ANDROID, "device-token", "session-id");
        when(devices.find(5L)).thenReturn(List.of(device));
        when(sessions.isSessionValid("session-id", 5L)).thenReturn(true);
        when(transport.enabled(PushDevice.Platform.ANDROID)).thenReturn(true);
        when(transport.send(device, 10L, "오늘 마감하는 할 일", "앱에서 내용을 확인하세요."))
                .thenReturn(MobilePushTransport.Outcome.INVALID_DEVICE);

        var notification = Notification.builder().id(10L).member(member).message("개인 할 일")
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
        when(sessions.isSessionValid("session-id", 5L)).thenReturn(false);
        delivery.deliver(notification);
        verify(transport, times(2)).send(any(), anyLong(), anyString(), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void actionablePushHonorsQuietHoursRoomExceptionsAndMutedRooms() throws Exception {
        var devices = mock(PushDeviceService.class);
        var transport = mock(MobilePushTransport.class);
        var sessions = mock(RefreshTokenService.class);
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq("sending"), any(Duration.class))).thenReturn(true);
        var rooms = mock(ChatRoomService.class);
        var participants = mock(ChatRoomMemberService.class);
        var room = mock(spring.study.chat.entity.ChatRoom.class);
        var membership = mock(spring.study.chat.entity.ChatRoomMember.class);
        var member = mock(Member.class);
        when(member.getId()).thenReturn(8L);
        when(member.quietAt(any())).thenReturn(true);
        when(rooms.find("r")).thenReturn(room);
        when(participants.find(member, room)).thenReturn(membership);
        var ios = new PushDevice("i", 8L, PushDevice.Platform.IOS, "apns", "session").withActions(true);
        when(devices.find(8L)).thenReturn(List.of(ios));
        when(sessions.isSessionValid("session", 8L)).thenReturn(true);
        when(transport.enabled(PushDevice.Platform.IOS)).thenReturn(true);
        when(transport.send(ios, 11L, "새 채팅", "앱에서 내용을 확인하세요.", "STUDY_CHAT"))
                .thenReturn(MobilePushTransport.Outcome.SENT);
        var delivery = new PushDelivery(devices, transport, redis, rooms, participants, sessions);
        var notification = Notification.builder().id(11L).member(member).message("비공개")
                .readStatus(Status.UNREAD).notiGroup(Group.CHAT).url("r").build();
        notification.changeUpdateTime(LocalDateTime.now());
        notification.setTargetId("m");
        delivery.deliver(notification);
        verifyNoInteractions(devices);
        when(membership.isBypassQuiet()).thenReturn(true);
        delivery.deliver(notification);
        when(membership.isPushMuted()).thenReturn(true);
        delivery.deliver(notification);
        verify(transport).send(ios, 11L, "새 채팅", "앱에서 내용을 확인하세요.", "STUDY_CHAT");
        var result = delivery.summary(PushDevice.Platform.IOS);
        org.assertj.core.api.Assertions.assertThat(result.sent()).isOne();
        org.assertj.core.api.Assertions.assertThat(result.percent()).isEqualTo(100);
    }
}
