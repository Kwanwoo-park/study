package spring.study.playground.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import spring.study.common.component.RequestRateLimiter;
import spring.study.jwt.service.MemberTokenCacheService;
import spring.study.member.component.MemberCacheEventListener;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.entity.BattleElement;
import spring.study.playground.facade.AvatarFacade;
import spring.study.playground.service.AvatarService;
import spring.study.playground.service.RooftopHistoryService;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import({MemberService.class, MemberCacheEventListener.class, WithdrawalEventsTest.Config.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WithdrawalEventsTest {
    @MockitoBean MemberTokenCacheService cache;
    @MockitoBean RooftopAccess access;
    @MockitoBean AvatarService avatars;
    @MockitoBean RooftopHistoryService history;
    @Autowired MemberService members;
    @Autowired TransactionTemplate transactions;
    @Autowired RooftopRoom room;
    @Autowired RooftopSocket socket;

    @TestConfiguration
    static class Config {
        @Bean RooftopRoom room() { return new RooftopRoom(mock(RooftopJournal.class)); }

        @Bean
        RooftopSocket socket(RooftopAccess access, RooftopRoom room, AvatarService avatars, RooftopHistoryService history) {
            return new RooftopSocket(access, room, new RooftopVisits(room, avatars), mock(RooftopChat.class), history,
                    mock(AvatarFacade.class), new ObjectMapper(), mock(RequestRateLimiter.class), mock(RooftopGrowth.class), mock(RooftopResultWriter.class)) {
                @Override void start() {} // No background ticks during transaction assertions.
            };
        }
    }

    @Test
    void onlyACommittedWithdrawalEvictsCacheAndClosesTheSession() throws Exception {
        var member = members.save(Member.builder().email("leave@example.test").pwd("unused").name("visitor")
                .role(Role.USER).phone("01090000051").birth("2000-01-01").profile("default.png").build());
        long id = member.getId();
        var login = new RooftopAccess.Login(id, "device", "127.0.0.1");
        when(access.current(login)).thenReturn(member);
        when(avatars.load(id)).thenReturn(new AvatarProfile(AvatarLook.DEFAULT, null, null, BattleElement.WATER));
        when(history.page(id, null)).thenReturn(new RooftopHistoryService.Page(List.of(), null));
        var session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("withdrawal");
        when(session.getAttributes()).thenReturn(Map.of(RooftopAccess.LOGIN, login));
        when(session.isOpen()).thenReturn(true);
        socket.afterConnectionEstablished(session);
        transactions.executeWithoutResult(tx -> {
            members.deleteById(id);
            tx.setRollbackOnly();
        });
        verify(cache, never()).delete(id);
        verify(session, never()).close(any(CloseStatus.class));
        assertThat(room.size()).isOne();
        transactions.executeWithoutResult(tx -> {
            members.deleteById(id);
            verify(cache, never()).delete(id);
            assertThat(room.size()).isOne();
        });
        verify(cache).delete(id);
        verify(session).close(any(CloseStatus.class));
        assertThat(room.size()).isZero();
    }
}
