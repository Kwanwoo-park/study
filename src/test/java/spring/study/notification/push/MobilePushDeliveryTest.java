package spring.study.notification.push;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.member.entity.Member;
import spring.study.jwt.service.RefreshTokenService;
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
    void deliversDueAlertsWithoutPrivateTextAndRemovesExpiredDevices() throws Exception {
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

        notification.setUrl("/admin/report");
        delivery.deliver(notification);
        notification.setUrl("/todo");
        when(sessions.isSessionValid("session-id", 5L)).thenReturn(false);
        delivery.deliver(notification);
        verify(transport, times(1)).send(any(), anyLong(), anyString(), anyString());
    }
}
