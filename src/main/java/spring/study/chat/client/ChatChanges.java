package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import spring.study.chat.dto.CallTakenEvent;
import spring.study.chat.entity.ChatRoom;
import spring.study.chat.repository.ChatRoomMemberRepository;
import spring.study.member.entity.Member;

import java.time.Duration;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChatChanges {
    public record Event(long cursor, String roomId, String action, String id, String actor, boolean mine) {}
    public record Page(long nextCursor, boolean hasMore, boolean reset, List<Event> events) {}

    private final ChatRoomMemberRepository members;
    private final JdbcTemplate db;
    private final SimpMessagingTemplate socket;

    @Transactional
    public void room(ChatRoom room, Member actor, String kind, String id) {
        // Acquire inbox locks in the same order across rooms. Each account has
        // its own gap-free revision, so concurrent commits cannot skip pages.
        members.findByRoom(room).stream().map(m -> m.getMember()).sorted(Comparator.comparing(Member::getId))
                .forEach(m -> append(m, room.getRoomId(), kind, id, actor));
    }

    @Transactional
    public void personal(Member me, String room, String kind, String id) {
        append(me, room, kind, id, me);
    }

    private void append(Member recipient, String room, String kind, String id, Member actor) {
        long owner = recipient.getId();
        db.update("insert into chat_change_cursor(owner_id,revision) values(?,1) on duplicate key update revision=revision+1", owner);
        long revision = current(owner);
        boolean mine = Objects.equals(actor.getId(), owner);
        String who = kind.equals("READ") ? actor.displayName() : null;
        db.update("insert into chat_change(owner_id,revision,room_key,kind,message_key,actor,own_event,created_at) values(?,?,?,?,?,?,?,?)",
                owner, revision, room, kind, id, who, mine, System.currentTimeMillis());
        String email = recipient.getEmail();
        Event event = new Event(revision, room, kind, id, who, mine);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { emit(email, event); }
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void callTaken(CallTakenEvent taken) {
        emit(taken.email(), new Event(0, taken.roomId(), "CALL_TAKEN", taken.callId(), null, true));
    }

    public void emit(String email, Event event) {
        try { socket.convertAndSendToUser(email, "/queue/chat-events", event); }
        catch (RuntimeException e) { log.warn("Chat event delivery deferred to sync, kind={}", event.action()); }
    }

    private long current(long owner) {
        return db.queryForObject("select coalesce(max(revision),0) from chat_change_cursor where owner_id=?", Long.class, owner);
    }

    @Transactional(readOnly = true)
    public Page page(long owner, Long after) {
        long head = current(owner);
        if (after == null || after > head || after < 0) return new Page(head, false, after != null, List.of());
        if (after == head) return new Page(head, false, false, List.of());
        List<Event> records = db.query("select * from chat_change where owner_id=? and revision>? order by revision limit 101",
                (r,n) -> new Event(r.getLong("revision"), r.getString("room_key"), r.getString("kind"),
                        r.getString("message_key"), r.getString("actor"), r.getBoolean("own_event")), owner, after);
        if (records.isEmpty()) return new Page(head, false, true, List.of());
        for(int i=0;i<records.size();i++)
            if(records.get(i).cursor()!=after+i+1) return new Page(head,false,true,List.of());
        List<Event> page = records.subList(0, Math.min(100, records.size()));
        return new Page(page.get(page.size()-1).cursor(), records.size()>100, false, page);
    }

    @Scheduled(fixedDelay = 3600000)
    public void clean() {
        long now = System.currentTimeMillis();
        db.update("delete from chat_change where created_at<?", now-Duration.ofDays(14).toMillis());
        db.update("delete from chat_cloud_draft where changed_at<?", now-Duration.ofDays(30).toMillis());
        db.update("delete from chat_client_issue where created_at<?", now-Duration.ofDays(30).toMillis());
    }
}
