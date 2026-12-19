package spring.study;
import spring.study.studio.facade.CollaborationFacade;
import java.util.*;
import java.util.concurrent.*;
import jakarta.persistence.*;
import org.junit.jupiter.api.*;
import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.transaction.annotation.*;
import spring.study.chat.entity.*;
import spring.study.chat.repository.*;
import spring.study.chat.service.*;
import spring.study.chat.facade.ChatFacade;
import spring.study.common.component.TransactionRunner;
import spring.study.common.time.ServiceTime;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.*;
import spring.study.member.repository.MemberRepository;
import spring.study.member.service.MemberService;
import spring.study.notification.service.NotificationService;
import spring.study.studio.Marks;
import spring.study.studio.social.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
@DataJpaTest(showSql=false,properties={"spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.ANY,connection=EmbeddedDatabaseConnection.H2)
@Import({ChatRoomService.class,ChatRoomMemberService.class,MemberService.class,NotificationService.class,TransactionRunner.class,
       RoomAccess.class,Marks.class,Meetings.class,RoomCollaboration.class,CollaborationFacade.class,ChatFacade.class})
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class CollaborationPersistenceTest {
    @Autowired MemberRepository members;
    @Autowired ChatRoomRepository rooms;
    @Autowired ChatRoomMemberRepository participants;
    @Autowired ChatFacade facade;
    @MockitoSpyBean ChatRoomService rs;
    @MockitoSpyBean ChatRoomMemberService ms;
    @MockitoBean spring.study.chat.client.ChatChanges changes;
    @MockitoBean ChatMessageService chat;
    @MockitoBean ChatMessageHiddenService hidden;
    @MockitoBean ChatMessageImgService imgs;
    @MockitoBean ChatImageUploadService uploads;
    @MockitoBean spring.study.aws.service.ImageS3Service images;
    @MockitoBean org.springframework.messaging.simp.SimpMessagingTemplate transport;
    @Autowired NotificationService notifications;
    @Autowired RoomCollaboration collab;
    @Autowired CollaborationFacade collaboration;
    @Autowired TransactionRunner tx;
    @PersistenceContext EntityManager em;
    Member member(String key) {
        return members.saveAndFlush(Member.builder().name(key).phone("0101000"+key).email(key+"@example.test")
                .pwd("unused").role(Role.USER).birth("2000-01-01").profile("profile.png").build());
    }
    MemberRequestDto request(Member m) { return MemberRequestDto.builder().email(m.getEmail()).build(); }
    @Test void concurrentDirect() throws Exception {
        var a=member("1001"); var b=member("1002");
        var ready=new CyclicBarrier(2);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var one=pool.submit(()->{ready.await(5,TimeUnit.SECONDS);return facade.createRoom(request(b),a);});
            var two=pool.submit(()->{ready.await(5,TimeUnit.SECONDS);return facade.createRoom(request(a),b);});
            var x=one.get(15,TimeUnit.SECONDS); var y=two.get(15,TimeUnit.SECONDS);
            var id=((Map<?,?>)x.getBody()).get("result");
            assertThat(((Map<?,?>)y.getBody()).get("result")).isEqualTo(id);
            assertThat(ms.directory(a)).hasSize(1);
            assertThat(ms.directory(b)).hasSize(1);
        } finally {pool.shutdownNow();}
    }
    @Test void reopensOnlyTheRequestingMemberAndNeverReusesAGroupName() {
        var a=member("4101"); var b=member("4102");
        var group=rs.createRoom(a.getEmail()+" "+b.getEmail(),2L);
        ms.save(a,group);ms.save(b,group);
        var first=((Map<?,?>)facade.createRoom(request(b),a).getBody()).get("room");
        var code=((ChatRoom)first).getRoomId();
        assertThat(code).isNotEqualTo(group.getRoomId());
        tx.write(()->{var room=rs.findForUpdate(code);ms.delete(a,room);room.subCount();return null;});
        facade.createRoom(request(a),b);
        assertThat(ms.exist(a,rs.find(code))).isFalse();
        facade.createRoom(request(b),a);
        assertThat(ms.exist(a,rs.find(code))).isTrue();
        assertThat(rs.find(code).getCount()).isEqualTo(2);
        assertThat(ms.directory(a)).hasSize(2);
    }

    @Test void onlyALegacyRoomWithTheExactPairIsAdopted() {
        var a = member("4201");
        var b = member("4202");
        var guest = member("4203");
        var name = b.getEmail() + " " + a.getEmail();
        var legacy = rooms.saveAndFlush(ChatRoom.builder().name(name).roomId("old-pair").count(2L).build());
        var extra = rooms.saveAndFlush(ChatRoom.builder().name(name).roomId("extra-guest").count(3L).build());
        for (var m : List.of(a,b)) {
            ms.save(m, legacy);
            ms.save(m, extra);
        }
        ms.save(guest, extra);
        var response = (Map<?,?>)facade.createRoom(request(b), a).getBody();
        assertThat(response.get("result")).isEqualTo(legacy.getId());
        assertThat(rs.find("old-pair").getDirectPair()).isEqualTo(ChatRoom.pair(a.getId(), b.getId()));
        assertThat(rs.find("extra-guest").getDirectPair()).isNull();
    }

    @Test void failedMembership() {
        var a=member("2001"); var b=member("2002");
        doThrow(new IllegalStateException("forced failure")).when(ms).save(argThat(m->m!=null&&m.getId().equals(b.getId())),any());
        assertThatThrownBy(()->facade.createRoom(request(b),a)).hasMessageContaining("forced failure");
        assertThat(ms.directory(a)).isEmpty();
        assertThat(ms.directory(b)).isEmpty();
    }
    @Test void leavingHostHandsOverToDeputyAndPreservesOpenWork() {
        var host=member("5101");var fallback=member("5102");var deputy=member("5103");
        var code=tx.write(()->{
            var room=rs.createRoom("team",3L);
            room.setHostId(host.getId());
            for (var member:List.of(host,fallback,deputy)) ms.save(member,room);
            return room.getRoomId();
        });
        collab.delegate(host,code,"DEPUTY",deputy.getId());
        collaboration.createTask(host,code,new TaskEdit("read",host.getId(),null));
        tx.write(()->{ms.delete(host,rs.findForUpdate(code));return null;});
        var details=collab.detail(deputy,code);
        assertThat(details.hostId()).isEqualTo(deputy.getId());
        assertThat(details.deputyId()).isNull();
        assertThat(details.tasks()).singleElement().satisfies(task->{
            assertThat(task.assigneeId()).isEqualTo(deputy.getId());
            assertThat(task.revision()).isPositive();
        });
    }

    @Test void groupAlerts() {
        var a=member("3001"); var b=member("3002");
        var r=rs.createRoom("review",2L);
        ms.save(a,r); var peer=ms.save(b,r);
        long poll=tx.write(()->{var p=new ChatPoll(r,"test",ServiceTime.now().minusDays(1),List.of("A","B"));
                    p.createdBy(a.getId()); p.confirm(0,ServiceTime.now().plusMinutes(15)); em.persist(p); return p.getId();});
        collaboration.remindMeeting(poll);
        notifications.notifyChat(List.of(peer),a,"message-one");
        collaboration.createTask(a,r.getRoomId(),new TaskEdit("review",b.getId(),ServiceTime.today()));
        notifications.notifyChat(List.of(peer),a,"message-two");
        var unread=notifications.findUnread(b);
        assertThat(unread).hasSize(3);
        assertThat(unread).filteredOn(n->n.getNotiGroup().name().equals("CHAT"))
                .singleElement().satisfies(n->assertThat(n.getTargetId()).isEqualTo("message-two"));
        notifications.markGroupUrlRead(b,spring.study.notification.entity.Group.CHAT,r.getRoomId());
        var targets=notifications.findUnread(b).stream().collect(java.util.stream.Collectors.toMap(
                n->n.getNotiGroup().name(),n->n.getTargetId()));
        assertThat(targets).containsOnlyKeys("MEETING","TASK");
        assertThat(targets.get("MEETING")).isEqualTo(Long.toString(poll));
        assertThat(targets.get("TASK")).isEqualTo(Long.toString(collab.detail(b,r.getRoomId()).tasks().get(0).id()));
    }

    @Test void replyQueryCountDoesNotDependOnRoomCount() {
        var a=member("4001"); var b=member("4002");
        for (int i=0;i<5;i++) {
            int number=i;
            tx.write(()->{
                var r=rs.createRoom("R"+number,2L);ms.save(a,r);ms.save(b,r);
                em.persist(ChatMessage.builder().id("q"+number).type(MessageType.TALK).message("question").member(a).room(r).build());
                em.persist(ChatMessage.builder().id("a"+number).type(MessageType.TALK).message("answer").member(b).room(r)
                        .replyToId("q"+number).build());
                return null;
            });
            if(i!=0 && i!=4) continue;
            var stats=em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
            stats.setStatisticsEnabled(true);
            try {
                long start=stats.getPrepareStatementCount();
                var replies=ms.unreadReplies(a);
                assertThat(replies).hasSize(i+1).allMatch(row->row.firstReplyId().startsWith("a"));
                assertThat(stats.getPrepareStatementCount()-start).isEqualTo(2);
            } finally {stats.setStatisticsEnabled(false);}
        }
    }
}
