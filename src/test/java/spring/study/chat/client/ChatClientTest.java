package spring.study.chat.client;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.event.TransactionalEventListenerFactory;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.*;
import org.springframework.web.server.ResponseStatusException;
import spring.study.chat.domain.*;
import spring.study.chat.entity.*;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.chat.repository.AudioCallStateStore;
import spring.study.chat.service.*;
import spring.study.common.service.JwtManager;
import spring.study.jwt.component.JwtAuthenticationFilter;
import spring.study.member.entity.Member;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChatClientTest {
    JdbcTemplate db;
    ChatChanges changes;
    TransactionTemplate tx;
    final SimpMessagingTemplate socket=mock(SimpMessagingTemplate.class);
    final Member me=mock(Member.class);
    final Member other=mock(Member.class);
    final ChatRoomService rooms=mock(ChatRoomService.class);
    final ChatRoomMemberService members=mock(ChatRoomMemberService.class);
    final ChatRoom room=mock(ChatRoom.class);
    final JwtManager auth=mock(JwtManager.class);

    @BeforeEach void prepare() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new FileSystemResource(
                "src/main/resources/db/mysql/V20261219_01__chat_clients.sql")).execute(source);
        db=new JdbcTemplate(source);
        tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        changes=new ChatChanges(mock(spring.study.chat.repository.ChatRoomMemberRepository.class),db,socket);
        when(me.getId()).thenReturn(1L);
        when(me.getEmail()).thenReturn("owner@example.invalid");
        when(other.getId()).thenReturn(2L);
        when(other.getEmail()).thenReturn("peer@example.invalid");
        when(auth.requireMember()).thenReturn(me);
        when(rooms.find("room")).thenReturn(room);
        when(members.exist(me,room)).thenReturn(true);
    }

    @AfterEach void close() {
        RequestContextHolder.resetRequestAttributes();
        db.execute("shutdown");
    }

    @Test void cursorIsPerAccountAndRollbackDoesNotLeak() {
        tx.executeWithoutResult(s->{
            changes.personal(me,"room","HIDDEN","x");
            s.setRollbackOnly();
        });
        verifyNoInteractions(socket);
        tx.executeWithoutResult(s->{
            for(int i=0;i<101;i++) changes.personal(me,"room","HIDDEN",Integer.toString(i));
        });
        assertEquals(101,changes.page(1,null).nextCursor());
        assertTrue(changes.page(2,0L).events().isEmpty());
        var first=changes.page(1,0L);
        assertEquals(100,first.events().size());
        assertTrue(first.hasMore());
        assertEquals("100",changes.page(1,first.nextCursor()).events().get(0).id());
        db.update("delete from chat_change where revision<50");
        assertTrue(changes.page(1,0L).reset());
    }

    @Test void devicePreferencesAreSessionBoundAndRetainedOnHeartbeat() {
        var devices=new ChatDevices(db,new MockEnvironment());
        var request=new MockHttpServletRequest();
        request.addHeader("X-Chat-Platform","MACOS");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertThrows(ResponseStatusException.class,()->devices.register(me,null));
        request.setAttribute(JwtAuthenticationFilter.SESSION_ID,"a");
        devices.register(me,new ChatDevices.Settings("Mac","os","1",false,true,true));
        assertFalse(devices.register(me,new ChatDevices.Settings(null,"os","2",null,null,null)).get(0).messages());
        assertTrue(devices.visible(1));
        assertFalse(devices.permits(1L,"a",false));
        assertTrue(devices.permits(1L,"a",true));
        assertTrue(devices.permits(1L,"b",false));
        assertTrue(devices.list(other).isEmpty());
    }

    @Test void draftConflictDoesNotOverwriteAnotherDevice() {
        var client=new ChatClientApiFacade(rooms,members,null,null,changes,null,null,null);
        var controller=new ClientController(auth,null,null,client,null,changes,db,null);
        var first=tx.execute(s->controller.save("room",new ClientController.Draft("one",0)));
        assertEquals(1,first.revision());
        var error=assertThrows(ResponseStatusException.class,()->tx.execute(s->
                controller.save("room",new ClientController.Draft("two",0))));
        assertEquals(HttpStatus.CONFLICT,error.getStatusCode());
        assertEquals(first,controller.draft("room"));
        when(members.exist(me,room)).thenReturn(false);
        assertThrows(ResponseStatusException.class,()->controller.draft("room"));
    }

    @Test void otherDevicesStopRingingOnlyAfterTheAnswerCommits() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(TransactionalEventListenerFactory.class);
            context.registerBean(ChatChanges.class, () -> changes);
            context.refresh();
            var ledger = new CallLedger(db, context, mock(AudioCallStateStore.class));
            var call = new AudioCall("call", "room", me.getEmail(), "One", "s",
                    other.getEmail(), "Two", null, AudioCallState.RINGING);
            ledger.start(call, me, List.of(other));

            tx.executeWithoutResult(status -> {
                ledger.answer(call, other, false);
                status.setRollbackOnly();
            });
            verifyNoInteractions(socket);
            tx.executeWithoutResult(status -> {
                ledger.answer(call, other, false);
                verifyNoInteractions(socket);
            });
            verify(socket).convertAndSendToUser(other.getEmail(), "/queue/chat-events",
                    new ChatChanges.Event(0, "room", "CALL_TAKEN", "call", null, true));
        }
    }

    @Test void historyKeepsMissedAndAnsweredCallsSeparate() {
        var store=mock(AudioCallStateStore.class);
        var ledger=new CallLedger(db,mock(org.springframework.context.ApplicationEventPublisher.class),store);
        var call=new AudioCall("call","room",me.getEmail(),"One","s",other.getEmail(),"Two",null,AudioCallState.RINGING);
        ledger.start(call,me,List.of(other));
        ledger.leave(call,me,true,"CANCELED");
        assertEquals("MISSED",ledger.history(other).get(0).outcome());
        assertEquals("CANCELED",ledger.history(me).get(0).outcome());
        var next=new AudioCall("next","room",me.getEmail(),"One","s",other.getEmail(),"Two",null,AudioCallState.RINGING);
        ledger.start(next,me,List.of(other));
        ledger.answer(next,other,false);
        ledger.answer(next,other,true);
        ledger.refresh(next,other,true);
        ledger.quality(other,"next",new CallLedger.Quality(45,0.5));
        ledger.leave(next,other,true,"ENDED");
        var row=ledger.history(other).stream().filter(r->r.id().equals("next")).findFirst().orElseThrow();
        assertEquals(1,row.transfers());
        assertEquals(1,row.recoveries());
        assertEquals(45,row.rttMs());
        assertNotNull(row.answeredAt());
        assertNotNull(row.endedAt());
        assertThrows(IllegalArgumentException.class,()->ledger.quality(other,"next",new CallLedger.Quality(-2,101.0)));
    }

    @Test void filesResumeOnceAndRespectVisibility(@TempDir Path root) throws Exception {
        var service=mock(ChatMessageService.class);
        var sender=mock(ChatSendApiFacade.class);
        doReturn(ResponseEntity.ok().build()).when(sender).messageSend(any());
        var client=new ChatClientApiFacade(rooms,members,service,null,changes,null,null,null);
        var storage=new AttachmentStorage(new MockEnvironment().withProperty("chat.files.root",root.toString()));
        var files=new ChatFiles(client,sender,auth,db,storage);
        var id=UUID.randomUUID().toString();
        var request=new ChatFiles.Start(id,"report.pdf",1048577);
        assertEquals(0,files.start("room",request).offset());
        byte[] data=Arrays.copyOf("%PDF-1.7".getBytes(),1048576);
        var input=new MockHttpServletRequest();
        input.setContent(data);
        assertFalse(files.put("room",id,0,input).ready());
        assertEquals(1048576,files.start("room",request).offset());
        var retry=new MockHttpServletRequest();
        retry.setContent(data);
        assertThrows(ResponseStatusException.class,()->files.put("room",id,0,retry));
        var last=new MockHttpServletRequest();
        last.setContent(new byte[]{1});
        assertTrue(files.put("room",id,1048576,last).ready());
        verify(sender,times(1)).messageSend(any());
        assertTrue(files.list("room").isEmpty());
        assertThrows(ResponseStatusException.class,()->files.get("room",id,0));
        var message=mock(ChatMessage.class);
        when(message.getStatus()).thenReturn(ChatMessageStatus.ACTIVE);
        when(service.findReference(room,me,id)).thenReturn(Optional.of(message));
        assertArrayEquals(new byte[]{1},files.get("room",id,1048576).getBody());
        when(message.getStatus()).thenReturn(ChatMessageStatus.DELETED_FOR_ALL);
        assertThrows(ResponseStatusException.class,()->files.get("room",id,0));
        assertThrows(IllegalArgumentException.class,()->ChatFiles.kind("../report.pdf"));
        assertFalse(ChatFiles.matches("fake.pdf","text".getBytes()));
    }
}
