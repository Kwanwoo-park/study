package spring.study.studio.ops;

import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class MaintenanceTest {
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void activePlanBlocksMemberWritesButAllowsReadsAndAdminRecovery() throws Exception {
        var store=mock(OpsStore.class);
        var maintenance=new Maintenance(store);
        var gate=new OpsControls(store,maintenance);
        var now=ServiceTime.now();
        long start=now.minusMinutes(5).atZone(ServiceTime.ZONE).toEpochSecond();
        long end=now.plusMinutes(5).atZone(ServiceTime.ZONE).toEpochSecond();
        when(store.list("maintenance",1)).thenReturn(java.util.List.of(new OpsStore.Event("점검",now,start,0,end,null,null)));
        maintenance.reload();
        assertThat(maintenance.current().active()).isTrue();
        var post=new MockHttpServletRequest("POST","/api/todo");
        for(var role:java.util.List.of(Role.USER,Role.ADMIN)) {
            var me=Member.builder().id(1L).role(role).build();
            SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(me,"",me.getAuthorities()));
            var response=new MockHttpServletResponse();
            assertThat(gate.preHandle(post,response,this)).isEqualTo(role==Role.ADMIN);
            assertThat(response.getStatus()).isEqualTo(role==Role.ADMIN?200:503);
            assertThat(gate.preHandle(new MockHttpServletRequest("GET","/api/todo"),new MockHttpServletResponse(),this)).isTrue();
        }
        when(store.list("maintenance",1)).thenReturn(java.util.List.of(new OpsStore.Event("지난 점검",now,start,0,start+1,null,null)));
        maintenance.reload();
        assertThat(maintenance.current().active()).isFalse();
        assertThat(maintenance.current().end()).isNull();
    }
}
