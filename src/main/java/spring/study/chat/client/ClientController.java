package spring.study.chat.client;

import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.entity.ChatRoom;
import spring.study.common.service.JwtManager;
import spring.study.common.web.ApiResponses;
import spring.study.member.entity.Member;
import java.util.*;
import org.springframework.data.redis.core.RedisTemplate;
import java.time.Duration;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat")
public class ClientController {
    private final JwtManager auth;
    private final ChatDevices devices;
    private final CallLedger ledger;
    private final ChatClientApiFacade client;
    private final spring.study.chat.facade.ChatSendApiFacade sender;

    public record Pending(String id,String roomId,String message,String replyToId) {}

    @PostMapping(value="/message/outbox",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> deliver(@RequestBody Pending body) {
        Member me = auth.requireMember();
        if(body.id()==null || !UUID.fromString(body.id()).toString().equals(body.id()))
            throw new IllegalArgumentException("전송 ID 오류");
        return sender.messageSend(spring.study.chat.dto.ChatMessageRequestDto.builder()
                .id(body.id()).roomId(body.roomId()).email(me.getEmail()).message(body.message())
                .replyToId(body.replyToId()).type(spring.study.chat.entity.MessageType.TALK).build());
    }

    @GetMapping("/client/badge")
    public ResponseEntity<Map<String, Object>> badge() {
        return ApiResponses.ok(Map.of("unread", client.unread(auth.requireMember())));
    }

    public record Alert(String action,String key,String text,String through,Long notification) {}

    @PostMapping("/rooms/{room}/alert")
    @Transactional
    public void alert(@PathVariable String room,@RequestBody Alert request) {
        Member me=auth.requireMember();
        client.readAlert(room,me,request.notification(),request.through());
        if("KW_REPLY".equals(request.action())) {
            if(request.key()==null || !UUID.fromString(request.key()).toString().equals(request.key())) throw new IllegalArgumentException();
            ResponseEntity<?> reply = sender.messageSend(
                    spring.study.chat.dto.ChatMessageRequestDto.builder().id(request.key()).roomId(room)
                    .type(spring.study.chat.entity.MessageType.TALK).email(me.getEmail()).message(request.text()).build());
            if(!reply.getStatusCode().is2xxSuccessful()) throw new ResponseStatusException(reply.getStatusCode());
        } else if(!"KW_READ".equals(request.action())) throw new IllegalArgumentException();
    }

    @GetMapping("/client/calls")
    public List<CallLedger.Entry> calls(@RequestParam(required = false) String roomId) {
        return ledger.history(auth.requireMember(), roomId);
    }

    @PatchMapping("/client/calls/{id}")
    public void quality(@PathVariable String id,@RequestBody CallLedger.Quality quality) {
        ledger.quality(auth.requireMember(),id,quality);
    }

    @GetMapping("/rooms/{room}/active-call")
    public List<CallLedger.Active> active(@PathVariable String room) {
        Member me=auth.requireMember();
        client.require(room,me);
        return ledger.available(me,room);
    }
    private final ChatChanges changes;
    private final JdbcTemplate db;
    private final RedisTemplate<String,String> redis;

    @GetMapping("/sync")
    public ResponseEntity<ChatChanges.Page> sync(@RequestParam(required=false) Long cursor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(changes.page(auth.requireMember().getId(), cursor));
    }

    @GetMapping("/client/release")
    public ResponseEntity<ApiResponses.Payload<ChatDevices.Release>> release() {
        auth.requireMember();
        return client.release();
    }

    @GetMapping("/client/preferences")
    public ResponseEntity<ApiResponses.Payload<ChatDevices.Alerts>> preferences() {
        return ApiResponses.object(devices.alerts(auth.requireMember().getId(), ChatDevices.session()));
    }

    @PutMapping("/client/devices")
    public List<ChatDevices.Device> register(@RequestBody ChatDevices.Settings body) {
        return client.register(auth.requireMember(), body);
    }

    @PostMapping("/client/issue")
    public void report(@RequestBody Map<String,String> body) {
        Member me = auth.requireMember();
        if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("chat:issue:"+me.getId(),"1",Duration.ofMinutes(1))))
            devices.issue(body.get("category"),body.get("version"));
    }

    @PostMapping("/rooms/{room}/typing")
    public void typing(@PathVariable String room) {
        Member me = auth.requireMember();
        ChatRoom entity = client.require(room,me);
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("chat:typing:"+me.getId()+":"+room,"1",Duration.ofSeconds(2)))) return;
        client.typing(entity,me);
    }

    @GetMapping("/rooms/{room}/online")
    public List<String> online(@PathVariable String room) {
        Member me = auth.requireMember();
        return client.online(room,me);
    }

    public record Draft(String content, long revision) {}

    @GetMapping("/rooms/{room}/draft")
    public Draft draft(@PathVariable String room) {
        Member me = auth.requireMember();
        client.require(room,me);
        return db.query("select content,revision from chat_cloud_draft where owner_id=? and room_key=?",
                r->r.next()?new Draft(r.getString(1),r.getLong(2)):new Draft("",0),me.getId(),room);
    }

    @PutMapping("/rooms/{room}/draft")
    @Transactional
    public Draft save(@PathVariable String room,@RequestBody Draft body) {
        Member me = auth.requireMember();
        client.require(room,me);
        if(body.content()==null || body.content().length()>255) throw new IllegalArgumentException("255자 이내로 입력해 주세요.");
        db.update("insert into chat_cloud_draft(owner_id,room_key,content,revision,changed_at) values(?,?,'',0,?) on duplicate key update revision=revision",
                me.getId(),room,System.currentTimeMillis());
        if(db.update("update chat_cloud_draft set revision=revision+1,content=?,changed_at=? where owner_id=? and room_key=? and revision=?",
                body.content(),System.currentTimeMillis(),me.getId(),room,body.revision())!=1)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"다른 기기에서 수정했습니다. 다시 불러와 주세요.");
        changes.personal(me,room,"DRAFT",null);
        return new Draft(body.content(),body.revision()+1);
    }
}
