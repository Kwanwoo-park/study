package spring.study.studio.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.client.ChatChanges;
import spring.study.member.entity.Member;
import spring.study.notification.service.NotificationService;
import spring.study.studio.social.TaskChange;
import spring.study.studio.social.TaskEdit;
import spring.study.studio.social.Meetings;
import spring.study.studio.social.RoomCollaboration;
import spring.study.studio.social.RoomNotice;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional
public class CollaborationFacade {
    private final Meetings meetings;
    private final RoomCollaboration tasks;
    private final NotificationService notifications;
    private final ChatChanges changes;

    public void delegate(Member actor, String code, String role, Long memberId) {
        tasks.delegate(actor, code, role, memberId)
                .ifPresent(room -> changes.room(room, actor, "ROOM", null));
    }

    public void createTask(Member owner, String room, TaskEdit edit) {
        tasks.create(owner, room, edit).ifPresent(this::send);
    }

    public void editTask(Member member, long id, TaskChange change) {
        tasks.edit(member, id, change).ifPresent(this::send);
    }

    public void remindTask(long id) {
        tasks.remind(id).ifPresent(this::send);
    }

    public void repeatMeeting(Member member, String room, long id, int weeks) {
        meetings.repeat(member, room, id, weeks).forEach(this::send);
    }

    public void editMeeting(Member member, String room, long id, Long revision, String notes, LocalDateTime at) {
        meetings.edit(member, room, id, revision, notes, at).ifPresent(this::send);
    }

    public void requestReplies(long id) {
        meetings.requestReplies(id).ifPresent(this::send);
    }

    public void remindMeeting(long id) {
        meetings.remind(id).ifPresent(this::send);
    }

    private void send(RoomNotice notice) {
        notice.deliver(notifications);
    }
}
