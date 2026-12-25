package spring.study.admin.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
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

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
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
        var original = repository.findById(address).orElseThrow();
        service.block(address, 8L);
        var saved = repository.findById(address).orElseThrow();

        assertThat(saved.getBlockedAt()).isEqualTo(original.getBlockedAt());
        assertThat(saved.getBlockedByMemberId()).isEqualTo(7L);
        assertThat(service.list()).hasSize(1);

        IpLocationService locations = mock(IpLocationService.class);
        when(locations.findForBlockedClient(address)).thenReturn(IpLocationResponse.unknown());
        var filter = new IpBlockFilter(new IpBlockClientAddress(List.of()), new IpBlockService(repository, event -> {}),
                new ObjectMapper(), new BlockedIpMessage(locations), mock(spring.study.admin.service.LoginMonitor.class));
        var request = new MockHttpServletRequest("POST", "/api/member/login");
        request.setRemoteAddr("2001:0db8:0:0:0:0:0:0004");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(chain.getRequest()).isNull();

        var allowed = new MockHttpServletRequest("POST", "/api/member/login");
        allowed.setRemoteAddr("2001:db8::5");
        filter.doFilter(allowed, new MockHttpServletResponse(), chain);
        assertThat(chain.getRequest()).isSameAs(allowed);
    }
}
