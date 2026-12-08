package spring.study.common.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import spring.study.admin.service.IpBlockService;
import spring.study.common.dto.IpLocationResponse;
import spring.study.common.service.IpLocationService;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IpBlockFilterTest {
    private static final String ADDRESS = "192.0.2.40";
    private final IpBlockService blocks = mock(IpBlockService.class);
    private final IpLocationService locations = mock(IpLocationService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final IpBlockFilter filter = new IpBlockFilter(new IpBlockClientAddress(List.of()), blocks,
            mapper, new BlockedIpMessage(locations));

    @Test
    void browserGetsTheKoreanBlockPageForAKoreanIpEvenWhenItPrefersEnglish() throws Exception {
        var request = request("/board/main", "text/html,application/xhtml+xml", Locale.ENGLISH);
        var response = reject(request, new IpLocationResponse("대한민국", null, null, "대한민국", true, "KR"));

        assertThat(response.getContentType()).startsWith("text/html");
        assertThat(response.getHeader(HttpHeaders.CONTENT_LANGUAGE)).isEqualTo("ko");
        assertThat(response.getContentAsString()).contains("<html lang=\"ko\">", "해킹이 의심되어 차단합니다");
    }

    @Test
    void apiKeepsItsJsonShapeAndUsesTheIpCountryFromAnOlderCacheEntry() throws Exception {
        var request = request("/api/board/load", "text/html", Locale.ENGLISH);
        var response = reject(request, new IpLocationResponse("일본", null, null, "일본", true, null));

        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getHeader(HttpHeaders.CONTENT_LANGUAGE)).isEqualTo("ja");
        var body = mapper.readTree(response.getContentAsString());
        assertThat(body.path("result").asInt()).isEqualTo(-403);
        assertThat(body.path("message").asText()).isEqualTo("ハッキングの疑いがあるため、アクセスをブロックします。");
    }

    @Test
    void unknownLocationUsesAPreferredSupportedBrowserLanguageAndOtherwiseEnglish() throws Exception {
        var browser = request("/board/main", "text/html", Locale.forLanguageTag("zh-TW"));
        var preferred = reject(browser, IpLocationResponse.unknown());
        assertThat(preferred.getHeader(HttpHeaders.CONTENT_LANGUAGE)).isEqualTo("zh-Hant");
        assertThat(preferred.getContentAsString()).contains("因疑似駭客攻擊，已封鎖存取。");

        var defaultLanguage = reject(request("/api/board/load", "application/json", null), IpLocationResponse.unknown());
        assertThat(defaultLanguage.getHeader(HttpHeaders.CONTENT_LANGUAGE)).isEqualTo("en");
        assertThat(defaultLanguage.getContentAsString()).contains("Access blocked due to suspected hacking.");
    }

    private MockHttpServletRequest request(String path, String accept, Locale locale) {
        var request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(ADDRESS);
        request.addHeader(HttpHeaders.ACCEPT, accept);
        if (locale != null) {
            request.addHeader(HttpHeaders.ACCEPT_LANGUAGE, locale.toLanguageTag());
            request.addPreferredLocale(locale);
        }
        return request;
    }

    private MockHttpServletResponse reject(MockHttpServletRequest request, IpLocationResponse location) throws Exception {
        when(blocks.isBlocked(ADDRESS)).thenReturn(true);
        when(locations.findForBlockedClient(ADDRESS)).thenReturn(location);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(chain.getRequest()).isNull();
        return response;
    }
}
