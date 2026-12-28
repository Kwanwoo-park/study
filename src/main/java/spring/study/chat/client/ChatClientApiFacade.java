package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.entity.*;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomMemberService;
import spring.study.chat.service.ChatRoomService;
import spring.study.jwt.entity.RefreshToken;
import spring.study.jwt.service.RefreshTokenService;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.entity.Notification;
import spring.study.notification.service.NotificationService;
import spring.study.studio.ops.Maintenance;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatClientApiFacade {
    private final ChatRoomService rooms;
    private final ChatRoomMemberService participants;
    private final ChatMessageService messages;
    private final NotificationService notifications;
    private final ChatChanges changes;
    private final ChatDevices devices;
    private final RefreshTokenService sessions;
    private final Maintenance maintenance;

    public ChatRoom require(String id, Member me) {
        ChatRoom room = rooms.find(id);
        if (room == null || !participants.exist(me, room)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return room;
    }

    public long unread(Member me) {
        return participants.directory(me).stream().mapToLong(spring.study.chat.dto.ChatRoomRow::unreadCount).sum();
    }

    public boolean messageExists(String id) {
        return messages.findExisting(id).isPresent();
    }

    public boolean readable(ChatRoom room, Member me, String id) {
        return messages.findReference(room, me, id).filter(m -> m.getStatus() == ChatMessageStatus.ACTIVE).isPresent();
    }

    public void readAlert(String room, Member me, Long notificationId, String through) {
        ChatRoom entity = require(room, me);
        Notification source = notificationId == null ? null : notifications.lockUnread(me, notificationId, Group.CHAT);
        if (source != null && !room.equals(source.getUrl())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var last = messages.findReference(entity, me, source == null ? through : source.getTargetId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (participants.advance(me, entity, last.getRegisterTime(), last.getId()))
            changes.room(entity, me, "READ", last.getId());
        if (source != null) notifications.updateRead(source);
        else notifications.markGroupUrlRead(me, Group.CHAT, room,
                messages.hasNewer(entity, me, last) ? last.getRegisterTime() : LocalDateTime.now());
    }

    public void typing(ChatRoom room, Member me) {
        var event = new ChatChanges.Event(0, room.getRoomId(), "TYPING", null, me.displayName(), false);
        participants.findMember(room, me).forEach(p -> changes.emit(p.getMember().getEmail(), event));
    }

    public List<String> online(String id, Member me) {
        return participants.findMember(require(id, me), me).stream().map(ChatRoomMember::getMember)
                .filter(m -> devices.visible(m.getId())).map(Member::displayName).toList();
    }

    public List<ChatDevices.Device> register(Member me, ChatDevices.Settings settings) {
        var devicesForAccount = devices.register(me, settings);
        var live = sessions.sessions(me.getId()).stream().map(RefreshToken::getSessionId).collect(Collectors.toSet());
        return devicesForAccount.stream().filter(device -> device.current() || live.contains(device.id())).toList();
    }

    public ChatDevices.Release release() {
        var plan = maintenance.current();
        String notice = plan.end() == null ? null : (plan.active() ? "점검 중 · " : "점검 예정 · ")
                + plan.message() + " (" + plan.start() + " ~ " + plan.end() + " KST)";
        return devices.release(notice);
    }
}
