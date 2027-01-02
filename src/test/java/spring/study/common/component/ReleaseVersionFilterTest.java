package spring.study.common.component;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReleaseVersionFilterTest {
    private ReleaseVersionFilter filter(String version) throws IOException {
        return new ReleaseVersionFilter(new ByteArrayResource(version.getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void hostedScreensAndApiShareThePackagedRelease() throws Exception {
        var filter = new ReleaseVersionFilter(new ClassPathResource("study-version.txt"));
        var response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/member/csrf"), response, new MockFilterChain());
        String version = response.getHeader("X-Study-Version");
        assertThat(version).matches("[1-9][0-9]{0,14}");
        for (String file : new String[]{"templates/fragments/common.html", "static/video-player.html",
                "games/alley.html", "http/blocked.html"}) {
            String html = new ClassPathResource(file).getContentAsString(StandardCharsets.UTF_8);
            assertThat(html).as(file).containsOnlyOnce("data-version=\"" + version + "\"");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/api/member/login", "/js/common/common.js"})
    void olderClientGetsRefreshBeforeTheResponseIsCommitted(String path) throws Exception {
        var request = new MockHttpServletRequest("GET", path);
        request.addHeader("X-Study-Client-Version", "99");
        var response = new MockHttpServletResponse();
        response.addHeader(HttpHeaders.VARY, "Accept-Encoding");

        filter("100\n").doFilter(request, response, (req, res) -> {
            response.setStatus(429);
            response.getWriter().write("retry later");
            response.flushBuffer();
        });

        assertThat(response.getHeader("X-Study-Version")).isEqualTo("100");
        assertThat(response.getHeader("X-Study-Refresh")).isEqualTo("1");
        assertThat(response.getHeaders(HttpHeaders.VARY)).contains("Accept-Encoding", "X-Study-Client-Version");
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentAsString()).isEqualTo("retry later");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"1800000000000", "1800000000001", "-1", "+1", "1.0", " 1", "0000000000000001"})
    void missingInvalidOrCurrentVersionNeverTriggersRefresh(String client) throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/mobile/capabilities");
        if (client != null) request.addHeader("X-Study-Client-Version", client);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter("1800000000000").doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(response.getHeader("X-Study-Version")).isEqualTo("1800000000000");
        assertThat(response.getHeader("X-Study-Refresh")).isNull();
        assertThat(response.getHeaders(HttpHeaders.VARY)).contains("X-Study-Client-Version");
    }

    @Test
    void rejectsAnInvalidBuildNumberAtStartup() {
        assertThatThrownBy(() -> filter("0")).isInstanceOf(IllegalArgumentException.class);
    }
}
