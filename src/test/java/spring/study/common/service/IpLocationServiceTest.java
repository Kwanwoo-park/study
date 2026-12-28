package spring.study.common.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import spring.study.common.config.IpLocationConfig;
import spring.study.common.dto.IpLocationResponse;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@SuppressWarnings("unchecked")
class IpLocationServiceTest {
    private static final String IP = "192.0.2.10";
    private static final String LOCATION_JSON = """
            {"country":"KR","region":"Gyeonggi-do","city":"Goyang-si"}
            """;

    private final ObjectMapper mapper = new ObjectMapper();
    private final RedisTemplate<String, String> redis = mock(RedisTemplate.class);
    private final ValueOperations<String, String> cache = mock(ValueOperations.class);
    private RestTemplate client;
    private MockRestServiceServer provider;

    @Test
    void onlyManualLookupCallsProviderByDefault() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(new MockEnvironment());
            context.registerBean(RedisTemplate.class, () -> redis);
            context.registerBean("ipLocationRestTemplate", RestTemplate.class, () -> client);
            context.registerBean(ObjectMapper.class, () -> mapper);
            context.register(IpLocationService.class);
            context.refresh();
            IpLocationService service = context.getBean(IpLocationService.class);
            assertThat(service.incidentLookupEnabled()).isTrue();
            assertThat(service.cachedLocations(List.of(IP))).isEmpty();
            assertThat(service.findForBlockedClient(IP)).isEqualTo(IpLocationResponse.unknown());
            verify(cache).multiGet(anyCollection());
            verify(cache).get("ip-location:" + IP);
            verifyNoMoreInteractions(cache);

            provider.expect(requestTo("https://ipinfo.io/" + IP + "/json"))
                    .andRespond(withSuccess(LOCATION_JSON, MediaType.APPLICATION_JSON));
            assertThat(service.find(IP).available()).isTrue();
            provider.verify();
        }
    }

    @Test
    void globalOptOutDisablesBothLookupsUnlessManualLookupIsExplicitlyEnabled() {
        IpLocationService service = new IpLocationService(redis, client, mapper, "https://ipinfo.io", "", false, null);
        assertThat(service.incidentLookupEnabled()).isFalse();
        assertThat(service.find(IP)).isEqualTo(IpLocationResponse.unknown());
        assertThat(service.findForBlockedClient(IP)).isEqualTo(IpLocationResponse.unknown());
        IpLocationService manual = new IpLocationService(redis, client, mapper, "https://ipinfo.io", "", false, true);
        assertThat(manual.incidentLookupEnabled()).isTrue();
        assertThat(manual.findForBlockedClient(IP)).isEqualTo(IpLocationResponse.unknown());
        provider.expect(requestTo("https://ipinfo.io/" + IP + "/json"))
                .andRespond(withSuccess(LOCATION_JSON, MediaType.APPLICATION_JSON));
        assertThat(manual.find(IP).available()).isTrue();
        provider.verify();
    }

    @Test
    void sessionMasksNeverReturnFullAddresses() {
        assertThat(spring.study.common.component.PrivacyMask.ip(IP)).isEqualTo("192.0.2.*");
        assertThat(spring.study.common.component.PrivacyMask.ip("2001:db8::9")).isEqualTo("2001:db8:0:0:*");
        assertThat(spring.study.common.component.PrivacyMask.email("sample@example.test")).isEqualTo("s***@example.test");
    }

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(cache);
        client = new IpLocationConfig().ipLocationRestTemplate(new RestTemplateBuilder());
        provider = MockRestServiceServer.bindTo(client).build();
    }

    @Test
    void internalAddressesHaveLocalLabelsAndNeverReachTheProvider() {
        IpLocationService service = new IpLocationService(redis, client, mapper, "https://ipinfo.io", "", null, true);
        List<String> addresses = List.of("192.168.1.10", "100.64.0.1", "100.127.255.255", "fc00::1", "fd12:3456::1");
        Map<String, IpLocationResponse> locations = service.cachedLocations(addresses);
        for (String address : addresses) {
            assertThat(locations).containsEntry(address, IpLocationResponse.internal());
            assertThat(service.find(address)).isEqualTo(IpLocationResponse.internal());
        }
        verifyNoMoreInteractions(cache);
        provider.verify();
    }

    @Test
    void listReadsDistinctPublicIpsOnceWithoutLookingUpMissesOrBrokenEntries() throws Exception {
        IpLocationService service = new IpLocationService(redis, client, mapper, "https://ipinfo.io", "", true, null);
        IpLocationResponse cached = new IpLocationResponse("대한민국", null, null, "대한민국", true, "KR");
        when(cache.multiGet(anyCollection())).thenReturn(Arrays.asList(
                null, "{broken", mapper.writeValueAsString(cached), mapper.writeValueAsString(IpLocationResponse.unknown())));

        Map<String, IpLocationResponse> result = service.cachedLocations(Arrays.asList(IP, IP, "127.0.0.1", "UNKNOWN", null,
                "192.0.2.11", "[2001:db8::1]", "2001:db8::1", "192.0.2.12"));

        verify(cache).multiGet(argThat(keys -> List.copyOf(keys).equals(List.of(
                "ip-location:" + IP, "ip-location:192.0.2.11", "ip-location:2001:db8::1", "ip-location:192.0.2.12"))));
        verifyNoMoreInteractions(cache);
        assertThat(result).containsEntry("127.0.0.1", IpLocationResponse.internal())
                .containsEntry("UNKNOWN", IpLocationResponse.unknown())
                .containsEntry("[2001:db8::1]", cached).containsEntry("2001:db8::1", cached)
                .doesNotContainKeys(IP, "192.0.2.11", "192.0.2.12");
        provider.verify();
    }

    @Test
    void listDoesNotFallBackToProviderWhenRedisIsUnavailable() {
        IpLocationService service = new IpLocationService(redis, client, mapper, "https://ipinfo.io", "", true, null);
        when(cache.multiGet(anyCollection())).thenThrow(new IllegalStateException("offline"));
        assertThat(service.cachedLocations(List.of())).isEmpty();
        assertThat(service.cachedLocations(List.of(IP, "127.0.0.1")))
                .containsOnlyKeys("127.0.0.1").containsValue(IpLocationResponse.internal());
        verify(cache).multiGet(anyCollection());
        provider.verify();
    }

    @Test
    void retriesCachedFailureAtIpinfoJsonEndpoint() throws Exception {
        when(cache.get("ip-location:" + IP)).thenReturn(mapper.writeValueAsString(IpLocationResponse.unknown()));
        provider.expect(requestTo("https://ipinfo.io/" + IP + "/json"))
                .andExpect(header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
                .andRespond(withSuccess(LOCATION_JSON, MediaType.APPLICATION_JSON));

        IpLocationService service = new IpLocationService(redis, client, mapper, "https://ipinfo.io", " test-token ", true, null);

        IpLocationResponse location = service.find(IP);
        assertThat(location.displayName()).isEqualTo("대한민국 · Gyeonggi-do · Goyang-si");
        assertThat(location.countryCode()).isEqualTo("KR");
        verify(cache).set(eq("ip-location:" + IP), anyString(), eq(Duration.ofDays(7)));
        provider.verify();
    }

    @Test
    void nextLookupRetriesConfiguredProviderPath() {
        String lookup = "https://location.example.test/lookup/" + IP;
        provider.expect(requestTo(lookup)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        provider.expect(requestTo(lookup)).andRespond(withSuccess(LOCATION_JSON, MediaType.APPLICATION_JSON));
        IpLocationService service = new IpLocationService(redis, client, mapper,
                "https://location.example.test/lookup", "", true, null);

        assertThat(service.find(IP)).isEqualTo(IpLocationResponse.unknown());
        assertThat(service.find(IP).available()).isTrue();
        verify(cache).set(eq("ip-location:" + IP), anyString(), eq(Duration.ofDays(7)));
        provider.verify();
    }

    @Test
    void rateLimitPausesProviderAndServesCache() throws Exception {
        String cachedIp = "192.0.2.11";
        IpLocationResponse cached = new IpLocationResponse("대한민국", null, null, "대한민국", true, "KR");
        when(cache.get("ip-location:" + cachedIp)).thenReturn(mapper.writeValueAsString(cached));
        provider.expect(requestTo("https://ipinfo.io/" + IP + "/json"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, "120"));
        IpLocationService service = new IpLocationService(redis, client, mapper, "https://ipinfo.io", "", true, null);

        assertThat(service.find(IP)).isEqualTo(IpLocationResponse.unknown());
        assertThat(service.find("192.0.2.12")).isEqualTo(IpLocationResponse.unknown());
        assertThat(service.find(cachedIp)).isEqualTo(cached);
        provider.verify();
    }

    @Test
    void limitsFailedLookupsForRepeatedRejectedRequests() {
        when(cache.setIfAbsent("ip-location-blocked-lookup:" + IP, "1", Duration.ofMinutes(1))).thenReturn(true, false);
        provider.expect(requestTo("https://ipinfo.io/" + IP + "/json"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        IpLocationService service = new IpLocationService(redis, client, mapper, "https://ipinfo.io", "", true, null);

        assertThat(service.findForBlockedClient(IP)).isEqualTo(IpLocationResponse.unknown());
        assertThat(service.findForBlockedClient(IP)).isEqualTo(IpLocationResponse.unknown());
        provider.verify();
    }
}
