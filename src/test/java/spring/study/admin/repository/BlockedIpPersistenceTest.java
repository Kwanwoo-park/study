package spring.study.admin.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.H2JpaTest;
import spring.study.admin.service.IpBlockService;
import spring.study.admin.entity.BlockedIp;
import spring.study.common.component.BlockedIpMessage;
import spring.study.common.component.IpBlockClientAddress;
import spring.study.common.dto.IpLocationResponse;
import spring.study.common.service.IpLocationService;
import spring.study.common.component.IpBlockFilter;
import spring.study.common.component.ClientIpResolver;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@H2JpaTest
@Import(IpBlockService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BlockedIpPersistenceTest {
    @Autowired BlockedIpRepository repository;
    @Autowired IpBlockService service;

    @Test
    @Transactional
    void oldAutomaticRecordsAreHistoricalAndCanBeExplicitlyBlockedAgain() {
        String address = "203.0.113.73";
        repository.saveAndFlush(new BlockedIp(address, null, "REPEATED_4XX", "/old", 404));
        repository.saveAndFlush(new BlockedIp("203.0.113.74", null, "LOGIN_FAILURES", null, null));
        repository.saveAndFlush(new BlockedIp("203.0.113.75", null, null, null, null));
        assertThat(service.isBlocked(address)).isFalse();
        assertThat(service.permits("203.0.113.74")).isTrue();
        assertThat(service.isBlocked("203.0.113.75")).isTrue();
        assertThat(service.previousAutomaticBlocks()).hasSize(2);
        service.block(address, 7L);
        assertThat(service.isBlocked(address)).isTrue();
        assertThat(service.previousAutomaticBlocks()).hasSize(1);
        assertThat(repository.findById(address).orElseThrow().getBlockedByMemberId()).isEqualTo(7L);
    }

    @Test
    void committedBlockAppliesToNewFiltersAndDuplicateRegistrationKeepsOriginalRecord() throws Exception {
        String address = ClientIpResolver.canonicalAddress("2001:db8::4");
        service.block(address, 7L);
        BlockedIp original = repository.findById(address).orElseThrow();
        service.block(address, 8L);
        BlockedIp saved = repository.findById(address).orElseThrow();

        assertThat(saved.getBlockedAt()).isEqualTo(original.getBlockedAt());
        assertThat(saved.getBlockedByMemberId()).isEqualTo(7L);
        assertThat(service.list()).hasSize(1);

        IpLocationService locations = mock(IpLocationService.class);
        when(locations.findForBlockedClient(address)).thenReturn(IpLocationResponse.unknown());
        IpBlockFilter filter = new IpBlockFilter(new IpBlockClientAddress(List.of()), new IpBlockService(repository, event -> {}),
                new ObjectMapper(), new BlockedIpMessage(locations), mock(spring.study.admin.service.LoginMonitor.class));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/member/login");
        request.setRemoteAddr("2001:0db8:0:0:0:0:0:0004");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(chain.getRequest()).isNull();

        MockHttpServletRequest allowed = new MockHttpServletRequest("POST", "/api/member/login");
        allowed.setRemoteAddr("2001:db8::5");
        filter.doFilter(allowed, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(allowed);
    }
}
