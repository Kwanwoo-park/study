package spring.study.admin.facade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.dto.SystemIncidentResponseDto;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.service.SystemIncidentService;
import spring.study.common.dto.IpLocationResponse;
import spring.study.common.service.IpLocationService;
import spring.study.common.web.ApiResponses;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminIncidentLocationTest {
    @Mock SystemIncidentService incidents;
    @Mock IpLocationService locations;
    @Spy DeploymentMetadata deployment;
    @InjectMocks AdminApiFacade admin;

    @Test
    void pendingListReadsOnlyTheCacheAndExplicitLookupUsesTheStoredAddress() {
        SystemIncident first = SystemIncident.builder().requestIp("192.0.2.10").build();
        SystemIncident second = SystemIncident.builder().requestIp("192.0.2.11").build();
        List<String> ips = List.of(first.getRequestIp(), second.getRequestIp());
        IpLocationResponse cached = new IpLocationResponse("대한민국", null, null, "대한민국", true, "KR");
        when(incidents.recentPending()).thenReturn(List.of(first, second));
        when(locations.cachedLocations(ips)).thenReturn(Map.of(first.getRequestIp(), cached));

        ResponseEntity<?> response = admin.systemIncidents();
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        List<?> pending = (List<?>) ((Map<?, ?>) response.getBody()).get("list");
        assertThat(pending).isEqualTo(List.of(
                new SystemIncidentResponseDto(first, cached),
                new SystemIncidentResponseDto(second, IpLocationResponse.unknown())));
        assertThat(((SystemIncidentResponseDto) pending.get(0)).requestIp()).isEqualTo("192.0.2.*");
        verify(locations).cachedLocations(ips);
        verifyNoMoreInteractions(locations);

        when(incidents.findRequestIp(42L)).thenReturn(second.getRequestIp());
        when(locations.find(second.getRequestIp())).thenReturn(cached);
        assertThat(admin.incidentLocation(42L).getBody()).isEqualTo(ApiResponses.payload(cached));
    }
}
