package spring.study.chat.preview;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.InputStreamEntity;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PublicLinkClientTest {
    private static final URI PAGE = URI.create("https://news.example.org/post");
    private final CloseableHttpClient http = mock(CloseableHttpClient.class);
    private final PublicLinkClient client = new PublicLinkClient(http);

    @AfterEach
    void close() {
        client.close();
    }

    @Test
    void rejectsUnsafeAuthoritiesBeforeConnecting() {
        for (String url : List.of("file:///tmp/file", "//news.example.org/page", "ftp://news.example.org",
                "http://localhost", "https://printer.local", "http://metadata.google.internal",
                "https://user@news.example.org", "http://news.example.org:443", "https://news.example.org:80",
                "https://news.example.org:8080", "https://8.8.8.8", "http://127.1", "http://2130706433",
                "http://0x7f000001", "https://[::1]", "https://[2606:4700:4700::1111]")) {
            assertThat(client.fetch(URI.create(url), false)).as(url).isEmpty();
        }
        verifyNoInteractions(http);
    }

    @Test
    void connectsWithTheValidatedAddressesWithoutLookingUpTheNameAgain() throws Exception {
        DnsResolver lookup = mock(DnsResolver.class);
        var dns = new PublicLinkClient.PublicDns(lookup);
        InetAddress v4 = InetAddress.getByName("8.8.8.8");
        InetAddress v6 = InetAddress.getByName("2606:4700:4700::1111");
        when(lookup.resolve(PAGE.getHost())).thenReturn(new InetAddress[]{v4, v6},
                new InetAddress[]{InetAddress.getLoopbackAddress()});

        var sockets = dns.resolve(PAGE.getHost(), 443);
        assertThat(sockets.get(0).getAddress()).isSameAs(v4);
        assertThat(sockets.get(1).getAddress()).isSameAs(v6);
        assertThatThrownBy(() -> dns.resolve(PAGE.getHost(), 443)).isInstanceOf(UnknownHostException.class);
    }

    @Test
    void oneSpecialAddressBlocksTheWholeDnsAnswer() throws Exception {
        DnsResolver lookup = mock(DnsResolver.class);
        var dns = new PublicLinkClient.PublicDns(lookup);
        InetAddress external = InetAddress.getByName("8.8.8.8");
        for (String ip : List.of("0.0.0.0", "10.0.0.1", "100.64.0.1", "127.0.0.1", "169.254.169.254",
                "172.16.0.1", "192.168.0.1", "192.0.2.1", "198.18.1.1", "203.0.113.1", "224.0.0.1",
                "255.255.255.255", "::", "::1", "::ffff:192.168.0.1", "fc00::1", "fe80::1",
                "64:ff9b::a00:1", "2001:db8::1", "2002:7f00:1::1", "ff02::1")) {
            when(lookup.resolve(PAGE.getHost())).thenReturn(new InetAddress[]{external, InetAddress.getByName(ip)});
            assertThatThrownBy(() -> dns.resolve(PAGE.getHost(), 443)).as(ip).isInstanceOf(UnknownHostException.class);
        }
    }

    @Test
    void checksRedirectTargetsAndBoundsRedirectChains() throws Exception {
        when(http.executeOpen(isNull(), any(HttpGet.class), isNull()))
                .thenReturn(redirect("//127.0.0.1/"), redirect("/loop"));
        assertThat(client.fetch(PAGE, true)).isEmpty();
        verify(http).executeOpen(isNull(), any(HttpGet.class), isNull());
        assertThat(client.fetch(PAGE, false)).isEmpty();
        verify(http, times(5)).executeOpen(isNull(), any(HttpGet.class), isNull());
    }

    @Test
    void returnsOnlyTheHtmlPrefixWithFinalUriAndCharset() throws Exception {
        String type = "text/html; charset=EUC-KR";
        var body = new ByteArrayInputStream(new byte[160 * 1024]);
        when(http.executeOpen(isNull(), any(HttpGet.class), isNull()))
                .thenReturn(redirect("https://cdn.example.org:443/article"), response(type, body, -1));

        var result = client.fetch(URI.create("http://news.example.org:80/"), false).orElseThrow();
        assertThat(result.uri()).isEqualTo(URI.create("https://cdn.example.org:443/article"));
        assertThat(result.contentType()).isEqualTo(type);
        assertThat(result.body()).hasSize(128 * 1024);
        assertThat(body.available()).isEqualTo(32 * 1024);
    }

    @Test
    void rejectsCompressedWrongTypePartialAndOversizeImages() throws Exception {
        int limit = 256 * 1024;
        var compressed = response("image/png", new ByteArrayInputStream(new byte[3]), 3);
        compressed.addHeader("Content-Encoding", "gzip");
        when(http.executeOpen(isNull(), any(HttpGet.class), isNull())).thenReturn(compressed,
                response("image/svg+xml", new ByteArrayInputStream(new byte[3]), 3),
                response("image/jpeg", new ByteArrayInputStream(new byte[3]), 4),
                response("image/gif", new ByteArrayInputStream(new byte[limit + 1]), -1),
                response("image/webp", new ByteArrayInputStream(new byte[limit]), -1));
        for (int i = 0; i < 4; i++) assertThat(client.fetch(PAGE, true)).isEmpty();
        assertThat(client.fetch(PAGE, true).orElseThrow().body()).hasSize(limit);
    }

    private static BasicClassicHttpResponse redirect(String location) {
        var response = new BasicClassicHttpResponse(302);
        response.addHeader("Location", location);
        return response;
    }

    private static BasicClassicHttpResponse response(String type, ByteArrayInputStream body, long length) {
        var response = new BasicClassicHttpResponse(200);
        response.addHeader("Content-Type", type);
        response.setEntity(new InputStreamEntity(body, length, ContentType.APPLICATION_OCTET_STREAM));
        return response;
    }
}
