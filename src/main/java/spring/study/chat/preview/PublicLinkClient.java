package spring.study.chat.preview;

import jakarta.annotation.PreDestroy;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.config.TlsConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.ManagedHttpClientConnectionFactory;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.utils.URIUtils;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.ProtocolException;
import org.apache.hc.core5.http.config.Http1Config;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.io.ModalCloseable;
import org.apache.hc.core5.util.Timeout;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Component
public class PublicLinkClient {
    private static final int HTML_LIMIT = 128 * 1024;
    private static final int IMAGE_LIMIT = 256 * 1024;
    private static final int MAX_REDIRECTS = 3;
    private static final long FETCH_TIMEOUT = TimeUnit.SECONDS.toNanos(3);
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    private static final Set<String> HTML = Set.of("text/html", "application/xhtml+xml");
    private static final Set<String> IMAGES = Set.of("image/jpeg", "image/png", "image/gif", "image/webp");
    private static final Set<String> PRIVATE_SUFFIXES = Set.of("localhost", "local", "localdomain", "lan",
            "home", "corp", "internal", "intranet", "arpa", "onion", "invalid", "test", "example", "alt");
    private static final List<IpAddressMatcher> SPECIAL_NETWORKS = Stream.of(
            "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
            "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24", "192.31.196.0/24", "192.52.193.0/24",
            "192.88.99.0/24", "192.168.0.0/16", "192.175.48.0/24", "198.18.0.0/15",
            "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/3", "168.63.129.16/32",
            "2001::/23", "2001:db8::/32", "2002::/16", "2620:4f:8000::/48", "3fff::/20"
    ).map(IpAddressMatcher::new).toList();

    public record Resource(URI uri, String contentType, byte[] body) {}

    private final CloseableHttpClient http;
    private final ScheduledThreadPoolExecutor timeouts = new ScheduledThreadPoolExecutor(1, task -> {
        Thread timer = new Thread(task, "preview-timeout");
        timer.setDaemon(true);
        return timer;
    });

    public PublicLinkClient() {
        this(createClient());
    }

    PublicLinkClient(CloseableHttpClient http) {
        this.http = http;
        timeouts.setRemoveOnCancelPolicy(true);
    }

    private static CloseableHttpClient createClient() {
        Timeout timeout = Timeout.ofSeconds(2);
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new PublicDns(SystemDefaultDnsResolver.INSTANCE))
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(timeout).setSocketTimeout(timeout).build())
                .setDefaultTlsConfig(TlsConfig.custom().setHandshakeTimeout(timeout).build())
                .setConnectionFactory(ManagedHttpClientConnectionFactory.builder().http1Config(
                        Http1Config.custom().setMaxHeaderCount(64).setMaxLineLength(8192).build()).build())
                .build();
        return HttpClients.custom().setConnectionManager(connections)
                .setUserAgent("KwanwooStudyLinkPreview/1.0 (+https://www.kwanwoo.site/)")
                .setDefaultRequestConfig(RequestConfig.custom().setAuthenticationEnabled(false)
                        .setConnectionRequestTimeout(timeout).setResponseTimeout(timeout).build())
                .disableCookieManagement().disableAuthCaching().disableContentCompression()
                .disableAutomaticRetries().disableRedirectHandling()
                .setConnectionReuseStrategy((request, response, context) -> false)
                .build();
    }

    @PreDestroy
    void close() {
        timeouts.shutdownNow();
        http.close(CloseMode.IMMEDIATE);
    }

    public Optional<Resource> fetch(URI uri, boolean image) {
        long deadline = System.nanoTime() + FETCH_TIMEOUT;
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS && allowed(uri); hop++) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0 || Thread.currentThread().isInterrupted()) break;
                HttpGet request = new HttpGet(uri);
                request.setHeader(HttpHeaders.ACCEPT, String.join(", ", image ? IMAGES : HTML));
                request.setHeader(HttpHeaders.ACCEPT_ENCODING, "identity");
                // A socket timeout alone restarts for every chunk of a slow stream.
                var timeout = timeouts.schedule(request::cancel, remaining, TimeUnit.NANOSECONDS);
                ClassicHttpResponse response = null;
                try {
                    response = http.executeOpen(null, request, null);
                    if (response.getCode() == 200) return read(response, uri, image);
                    if (!REDIRECTS.contains(response.getCode())) break;
                    Header location = response.getHeader(HttpHeaders.LOCATION);
                    if (location == null || location.getValue() == null || location.getValue().isBlank()) break;
                    uri = URIUtils.resolve(uri, location.getValue());
                } finally {
                    timeout.cancel(false);
                    // A graceful close can drain the rest of a large or unbounded entity.
                    if (response instanceof ModalCloseable modal) modal.close(CloseMode.IMMEDIATE);
                    else if (response != null) response.close();
                }
            }
        } catch (IOException | ProtocolException | IllegalArgumentException ignored) {
            // A missing or malformed preview must not interrupt the chat.
        }
        return Optional.empty();
    }

    private static Optional<Resource> read(ClassicHttpResponse response, URI uri, boolean image)
            throws IOException, ProtocolException {
        HttpEntity entity = response.getEntity();
        Header type = response.getHeader(HttpHeaders.CONTENT_TYPE);
        Header encoding = response.getHeader(HttpHeaders.CONTENT_ENCODING);
        if (entity == null || type == null || type.getValue() == null
                || encoding != null && !"identity".equalsIgnoreCase(encoding.getValue())) {
            return Optional.empty();
        }
        String mime = type.getValue().split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if (!(image ? IMAGES : HTML).contains(mime) || image && entity.getContentLength() > IMAGE_LIMIT) {
            return Optional.empty();
        }
        byte[] body = entity.getContent().readNBytes(image ? IMAGE_LIMIT + 1 : HTML_LIMIT);
        if (body.length == 0 || image && (body.length > IMAGE_LIMIT
                || entity.getContentLength() >= 0 && body.length != entity.getContentLength())) {
            return Optional.empty();
        }
        return Optional.of(new Resource(uri, type.getValue(), body));
    }

    private static boolean allowed(URI uri) {
        if (uri == null || uri.getHost() == null || uri.getRawUserInfo() != null) return false;
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        if (!https && !"http".equalsIgnoreCase(uri.getScheme())) return false;
        String host = uri.getHost();
        String authority = uri.getRawAuthority();
        if (!authority.equals(host) && !authority.equals(host + (https ? ":443" : ":80"))) return false;
        int dot = host.lastIndexOf('.');
        if (dot <= 0 || host.length() > 253 || host.indexOf(':') >= 0) return false;
        String suffix = host.substring(dot + 1).toLowerCase(Locale.ROOT);
        return !suffix.isEmpty() && Character.isLetter(suffix.charAt(0)) && !PRIVATE_SUFFIXES.contains(suffix);
    }

    // The connection operator uses these InetAddress instances directly, keeping the original host for TLS.
    record PublicDns(DnsResolver delegate) implements DnsResolver {
        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            InetAddress[] addresses = delegate.resolve(host);
            if (addresses == null || addresses.length == 0) throw new UnknownHostException();
            for (InetAddress address : addresses) {
                if (address instanceof Inet6Address && (address.getAddress()[0] & 0xe0) != 0x20) {
                    throw new UnknownHostException(); // Only global unicast 2000::/3.
                }
                String ip = address.getHostAddress();
                if (SPECIAL_NETWORKS.stream().anyMatch(network -> network.matches(ip))) {
                    throw new UnknownHostException();
                }
            }
            return addresses;
        }

        @Override
        public String resolveCanonicalHostname(String host) {
            return host;
        }
    }
}
