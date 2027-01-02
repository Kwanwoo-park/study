package spring.study.common.component;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class ReleaseVersionFilter extends OncePerRequestFilter {
    private static final String CLIENT_VERSION = "X-Study-Client-Version";
    private static final Pattern VERSION = Pattern.compile("[1-9][0-9]{0,14}");
    private final String version;
    private final long buildNumber;

    public ReleaseVersionFilter(@Value("classpath:study-version.txt") Resource resource) throws IOException {
        version = resource.getContentAsString(StandardCharsets.US_ASCII).strip();
        if (!VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("Invalid build number in study-version.txt");
        }
        buildNumber = Long.parseLong(version);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Study-Version", version);
        response.addHeader(HttpHeaders.VARY, CLIENT_VERSION);
        String client = request.getHeader(CLIENT_VERSION);
        if (client != null && VERSION.matcher(client).matches() && Long.parseLong(client) < buildNumber) {
            response.setHeader("X-Study-Refresh", "1");
        }
        chain.doFilter(request, response);
    }
}
