package spring.study.admin.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.admin.component.RedisMonitor;
import spring.study.admin.component.SystemResourceMonitor;
import spring.study.admin.facade.AdminSystemFacade;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class SystemPerformanceTest {
    @Spy JwtManager auth;
    @Spy SystemResourceMonitor resources;
    @Mock RedisMonitor redis;
    @InjectMocks AdminSystemFacade system;

    @Test
    void onlyAdminsCanReadLiveMetricsAndPollWithoutQueryingRedisOrQueues() throws Exception {
        String url = "/api/admin/system/performance";
        var mvc = MockMvcBuilders.standaloneSetup(new AdminApiController(auth, new CommonFacade(),
                null, system, null, null, null, null, null))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.USER).build());
        mvc.perform(get(url).param("since", "1000")).andExpect(status().isUnauthorized());
        verifyNoInteractions(resources);
        verify(auth, never()).logout();

        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.ADMIN).build());
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.result").value(1)).andExpect(jsonPath("$.recentHistory.length()").value(1))
                .andExpect(jsonPath("$.cpu.cores").isNumber()).andExpect(jsonPath("$.jvm.threads").isNumber())
                .andExpect(jsonPath("$.resourceHistory").doesNotExist()).andExpect(jsonPath("$.queues").doesNotExist());
        String since = resources.status().get("sampledAt").toString();
        mvc.perform(get(url).param("since", since)).andExpect(status().isOk())
                .andExpect(jsonPath("$.since").value(Long.parseLong(since))).andExpect(jsonPath("$.recentHistory").isEmpty());
        verifyNoInteractions(redis);
    }
}
