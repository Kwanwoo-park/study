package spring.study.admin.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.admin.component.RedisMonitor;
import spring.study.admin.component.SystemResourceMonitor;
import spring.study.admin.dto.RedisOverview;
import spring.study.admin.facade.AdminSystemApiFacade;
import spring.study.common.component.GlobalExceptionHandler;
import spring.study.common.facade.CommonApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class SystemPerformanceTest {
    @Spy JwtManager auth;
    @Spy SystemResourceMonitor resources;
    @Mock RedisMonitor redis;
    @InjectMocks AdminSystemApiFacade system;

    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new AdminApiController(auth, new CommonApiFacade(),
                null, system, null, null, null, null, null))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void metricsRequireAdminBeforeReadingResources() throws Exception {
        List<String> endpoints = List.of("/api/admin/system/performance", "/api/admin/redis/overview?target=MEMO");
        for (String endpoint : endpoints) mvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.USER).build());
        for (String endpoint : endpoints) mvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
        verifyNoInteractions(resources, redis);
        verify(auth, never()).logout();
    }

    @Test
    void redisAcceptsOnlyConfiguredConnections() throws Exception {
        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.ADMIN).build());
        String url = "/api/admin/redis/overview";
        mvc.perform(get(url).param("target", "OTHER")).andExpect(status().isBadRequest());
        verifyNoInteractions(redis);
        when(redis.overview(any())).thenReturn(new RedisOverview(123L, 0.6, null, List.of()));
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.sampledAt").value(123));
        verify(redis).overview(RedisOverview.Target.SERVICE);
        mvc.perform(get(url).param("target", "MEMO")).andExpect(status().isOk());
        verify(redis).overview(RedisOverview.Target.MEMO);
    }

    @Test
    void liveMetricsPollWithoutQueryingRedisOrQueues() throws Exception {
        when(auth.getLoginMember()).thenReturn(Member.builder().role(Role.ADMIN).build());
        String url = "/api/admin/system/performance";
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
