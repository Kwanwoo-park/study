package spring.study.common.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import spring.study.common.dto.IpLocationResponse;

import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

@Service
@Slf4j
public class IpLocationService {
    private static final String CACHE_PREFIX = "ip-location:";
    private static final String BLOCKED_LOOKUP_PREFIX = "ip-location-blocked-lookup:";
    private static final Duration CACHE_TTL = Duration.ofDays(7);
    private static final Duration DEFAULT_RATE_LIMIT_DELAY = Duration.ofMinutes(1);
    private static final IpLocationResponse UNKNOWN = IpLocationResponse.unknown();
    private final AtomicLong rateLimitedUntil = new AtomicLong();

    private final RedisTemplate<String, String> redisTemplate;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiToken;
    private final boolean blockedLookupEnabled;
    private final boolean incidentLookupEnabled;

    public IpLocationService(
            RedisTemplate<String, String> redisTemplate,
            @Qualifier("ipLocationRestTemplate") RestTemplate restTemplate,
            ObjectMapper objectMapper,
            @Value("${ip-location.base-url:${IP_LOCATION_BASE_URL:https://ipinfo.io}}") String baseUrl,
            @Value("${ip-location.api-token:${IPINFO_TOKEN:}}") String apiToken,
            @Value("${ip-location.external-enabled:${IP_LOCATION_EXTERNAL_ENABLED:}}") Boolean externalEnabled,
            @Value("${ip-location.incident-lookup-enabled:${IP_LOCATION_INCIDENT_LOOKUP_ENABLED:}}") Boolean incidentLookupEnabled) {
        // Honor an explicit global opt-out. By default only an administrator's manual lookup may call the provider.
        this.blockedLookupEnabled = Boolean.TRUE.equals(externalEnabled);
        this.incidentLookupEnabled = incidentLookupEnabled != null ? incidentLookupEnabled : !Boolean.FALSE.equals(externalEnabled);
        this.redisTemplate = redisTemplate;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.apiToken = apiToken;
    }

    public boolean incidentLookupEnabled() {
        return incidentLookupEnabled;
    }

    public IpLocationResponse find(String ipAddress) {
        return find(ipAddress, false);
    }

    public IpLocationResponse findForBlockedClient(String ipAddress) {
        return find(ipAddress, true);
    }

    // List views use only local results and one Redis read. A missing key can be looked up on demand.
    public Map<String, IpLocationResponse> cachedLocations(Collection<String> addresses) {
        HashMap<String, IpLocationResponse> locations = new HashMap<>();
        LinkedHashMap<String, List<String>> byKey = new LinkedHashMap<>();
        for (String address : new LinkedHashSet<>(addresses)) {
            String ip = normalize(address);
            if (ip == null) locations.put(address, UNKNOWN);
            else if (isInternal(ip)) locations.put(address, IpLocationResponse.internal());
            else byKey.computeIfAbsent(CACHE_PREFIX + ip, key -> new ArrayList<>()).add(address);
        }
        if (byKey.isEmpty()) return locations;

        List<String> values;
        try {
            values = redisTemplate.opsForValue().multiGet(byKey.keySet());
        } catch (RuntimeException unavailable) {
            return locations;
        }
        if (values == null || values.size() != byKey.size()) return locations;

        Iterator<String> entries = values.iterator();
        for (List<String> aliases : byKey.values()) {
            IpLocationResponse cached = decodeCache(entries.next());
            if (cached != null) aliases.forEach(address -> locations.put(address, cached));
        }
        return locations;
    }

    private IpLocationResponse find(String ipAddress, boolean blockedClient) {
        String normalizedIp = normalize(ipAddress);

        if (normalizedIp == null)
            return UNKNOWN;
        else if (isInternal(normalizedIp))
            return IpLocationResponse.internal();

        IpLocationResponse cached = readCache(normalizedIp);
        if (cached != null) return cached;
        boolean enabled = blockedClient ? blockedLookupEnabled : incidentLookupEnabled;
        if (!enabled || System.currentTimeMillis() < rateLimitedUntil.get()) return UNKNOWN;
        if (blockedClient && !reserveBlockedLookup(normalizedIp)) return UNKNOWN;

        try {
            String responseBody = restTemplate.exchange(buildRequest(normalizedIp), String.class).getBody();
            IpLocationResponse result = parse(responseBody);

            if (!UNKNOWN.equals(result)) writeCache(normalizedIp, result);

            return result;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
                long retryAt = retryAt(exception.getResponseHeaders());
                rateLimitedUntil.accumulateAndGet(retryAt, Math::max);
                log.warn("IP location provider rate limit reached; retry after {}", Instant.ofEpochMilli(retryAt));
            } else {
                log.debug("IP location provider returned HTTP {}", exception.getStatusCode().value());
            }
        } catch (Exception exception) {
            log.debug("IP location lookup failed: {}", exception.getClass().getSimpleName());
        }
        return UNKNOWN;
    }

    private boolean reserveBlockedLookup(String ipAddress) {
        try {
            return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(
                    BLOCKED_LOOKUP_PREFIX + ipAddress, "1", DEFAULT_RATE_LIMIT_DELAY));
        } catch (RuntimeException cacheFailure) {
            // Rejected requests fall back to the browser language when we cannot rate-limit a lookup.
            return false;
        }
    }

    private RequestEntity<Void> buildRequest(String ipAddress) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(baseUrl).pathSegment(ipAddress);
        boolean ipInfoLegacy = "ipinfo.io".equalsIgnoreCase(builder.build().getHost());
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));

        if (ipInfoLegacy) builder.pathSegment("json");
        if (apiToken != null && !apiToken.isBlank()) {
            if (ipInfoLegacy) headers.setBearerAuth(apiToken.trim());
            else builder.queryParam("token", apiToken.trim());
        }

        URI uri = builder.build().encode().toUri();
        return RequestEntity.get(uri).headers(headers).build();
    }

    private long retryAt(HttpHeaders headers) {
        long now = System.currentTimeMillis();
        long defaultRetryAt = now + DEFAULT_RATE_LIMIT_DELAY.toMillis();
        String retryAfter = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (retryAfter == null) return defaultRetryAt;

        try {
            long seconds = Math.max(1, Math.min(Long.parseLong(retryAfter.trim()), Duration.ofDays(1).toSeconds()));
            return now + Duration.ofSeconds(seconds).toMillis();
        } catch (NumberFormatException ignored) {
            try {
                return Math.max(defaultRetryAt, headers.getFirstDate(HttpHeaders.RETRY_AFTER));
            } catch (IllegalArgumentException invalidDate) {
                return defaultRetryAt;
            }
        }
    }

    private IpLocationResponse parse(String responseBody) throws Exception {
        if (responseBody == null || responseBody.isBlank())
            return UNKNOWN;
        JsonNode root = objectMapper.readTree(responseBody);

        if (root.path("bogon").asBoolean(false))
            return IpLocationResponse.internal();

        String country = text(root, "country");
        String countryCode = text(root, "country_code");
        if (countryCode == null && country != null && country.matches("[A-Za-z]{2}")) countryCode = country;
        if (countryCode != null) {
            countryCode = countryCode.toUpperCase(Locale.ROOT);
            country = localizeCountry(countryCode);
        }
        String region = text(root, "region");
        String city = text(root, "city");
        Set<String> parts = new LinkedHashSet<>();

        addPart(parts, country);
        addPart(parts, region);
        addPart(parts, city);

        if (parts.isEmpty())
            return UNKNOWN;

        return new IpLocationResponse(country, region, city, String.join(" · ", parts), true, countryCode);
    }

    private IpLocationResponse readCache(String ipAddress) {
        try {
            return decodeCache(redisTemplate.opsForValue().get(CACHE_PREFIX + ipAddress));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private IpLocationResponse decodeCache(String json) {
        if (json == null) return null;
        try {
            IpLocationResponse cached = objectMapper.readValue(json, IpLocationResponse.class);
            if (cached == null || cached.displayName() == null || cached.displayName().isBlank()) return null;
            return UNKNOWN.equals(cached) ? null : cached;
        } catch (JsonProcessingException malformed) {
            return null;
        }
    }

    private void writeCache(String ipAddress, IpLocationResponse response) {
        try {
            redisTemplate.opsForValue().set(CACHE_PREFIX + ipAddress, objectMapper.writeValueAsString(response), CACHE_TTL);
        } catch (Exception ignored) {
            // 지역 캐시 실패는 원래 요청의 성공 여부에 영향을 주지 않는다.
        }
    }

    private String normalize(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank() || "UNKNOWN".equalsIgnoreCase(ipAddress))
            return null;
        String value = ipAddress.trim();

        if (value.startsWith("[") && value.endsWith("]"))
            value = value.substring(1, value.length() - 1);

        if (!isIpLiteral(value))
            return null;

        return value;
    }

    private boolean isIpLiteral(String value) {
        if (value.indexOf(':') >= 0)
            return value.matches("[0-9a-fA-F:]+");

        String[] parts = value.split("\\.", -1);

        if (parts.length != 4)
            return false;

        for (String part : parts) {
            if (!part.matches("\\d{1,3}"))
                return false;

            int number = Integer.parseInt(part);

            if (number > 255)
                return false;
        }

        return true;
    }

    private boolean isInternal(String ipAddress) {
        try {
            InetAddress address = InetAddress.getByName(ipAddress);

            byte[] bytes = address.getAddress();
            // Shared IPv4 (100.64.0.0/10) and unique local IPv6 (fc00::/7) have no public location.
            boolean sharedV4 = bytes.length == 4 && bytes[0] == 100 && (bytes[1] & 0xc0) == 0x40;
            boolean localV6 = bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
            return sharedV4 || localV6 || address.isAnyLocalAddress() || address.isLoopbackAddress()
                    || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress();
        } catch (Exception exception) {
            return true;
        }
    }

    private String localizeCountry(String countryCode) {
        if (countryCode == null || countryCode.length() != 2)
            return countryCode;

        String localized = new Locale("", countryCode.toUpperCase(Locale.ROOT)).getDisplayCountry(Locale.KOREAN);

        return localized.isBlank() ? countryCode : localized;
    }

    private String text(JsonNode root, String field) {
        String value = root.path(field).asText("").trim();

        return value.isEmpty() ? null : value;
    }

    private void addPart(Set<String> parts, String value) {
        if (value != null && !value.isBlank())
            parts.add(value);
    }
}
