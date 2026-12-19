package spring.study.admin.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.admin.component.RedisMonitor;
import spring.study.admin.dto.RedisOverview;
import spring.study.admin.facade.AdminSystemFacade;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class RedisOverviewTest {
    @Spy JwtManager auth;
    @Mock RedisMonitor monitor;
    @InjectMocks AdminSystemFacade system;

    @Test
    void onlyAdminsCanQueryConfiguredConnections() throws Exception {
        String url = "/api/admin/redis/overview";
        var mvc = MockMvcBuilders.standaloneSetup(new AdminApiController(auth, new CommonFacade(),
                null, system, null, null, null, null, null))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.USER).build());
        mvc.perform(get(url).param("target", "MEMO")).andExpect(status().isUnauthorized());
        verifyNoInteractions(monitor);

        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.ADMIN).build());
        mvc.perform(get(url).param("target", "OTHER")).andExpect(status().isBadRequest());
        verifyNoInteractions(monitor);
        when(monitor.overview(any())).thenReturn(new RedisOverview(123L, 0.6, null, List.of()));
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.sampledAt").value(123));
        verify(monitor).overview(RedisOverview.Target.SERVICE);
        mvc.perform(get(url).param("target", "MEMO")).andExpect(status().isOk());
        verify(monitor).overview(RedisOverview.Target.MEMO);
    }
}
