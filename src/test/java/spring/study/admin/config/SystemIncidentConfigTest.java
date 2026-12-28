package spring.study.admin.config;

import jakarta.servlet.AsyncContext;
import jakarta.servlet.ServletRegistration;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServer;
import org.springframework.boot.webmvc.error.DefaultErrorAttributes;
import org.springframework.boot.webmvc.error.ErrorAttributes;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import spring.study.admin.facade.SystemIncidentFacade;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

@Tag("infrastructure")
class SystemIncidentConfigTest {
    @Test
    void recordsFinalTomcatErrorsOnceEvenWhenAsync() throws Exception {
        LinkedBlockingQueue<RecordedIncident> recorded = new LinkedBlockingQueue<>();
        SystemIncidentFacade incidents = mock(SystemIncidentFacade.class);
        doAnswer(call -> {
            HttpServletRequest request = call.getArgument(0);
            recorded.add(new RecordedIncident(request.getRequestURI(), call.getArgument(1), call.getArgument(2)));
            return null;
        }).when(incidents).record(any(HttpServletRequest.class), anyInt(), nullable(Throwable.class));
        DefaultErrorAttributes errors = new DefaultErrorAttributes();
        StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("incidents", incidents, "errors", errors));
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
        factory.setAddress(InetAddress.getByName("127.0.0.1"));
        new SystemIncidentConfig().systemIncidentAccessLog(beans.getBeanProvider(SystemIncidentFacade.class),
                beans.getBeanProvider(ErrorAttributes.class)).customize(factory);

        IllegalStateException failure = new IllegalStateException("dependency unavailable");
        AsyncRequestNotUsableException disconnected = new AsyncRequestNotUsableException(
                "Response not usable after response errors.");
        AsyncRequestNotUsableException writeFailure = new AsyncRequestNotUsableException(
                "ServletOutputStream failed to write", new IOException("server output failed"));
        WebServer server = factory.getWebServer(context -> {
            ServletRegistration.Dynamic servlet = context.addServlet("response-fixture", new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    String path = request.getRequestURI();
                    if (path.equals("/missing")) {
                        response.sendError(404);
                    } else if (path.equals("/async-unavailable") || path.equals("/api/notification/stream")) {
                        AsyncContext async = request.startAsync();
                        boolean stream = path.equals("/api/notification/stream");
                        Exception error = failure;
                        if (stream) error = "closed".equals(request.getParameter("state")) ? disconnected : writeFailure;
                        errors.resolveException(request, response, null, error);
                        async.start(() -> {
                            ((HttpServletResponse) async.getResponse()).setStatus(stream ? 500 : 503);
                            async.complete();
                        });
                    } else {
                        response.setStatus(Integer.parseInt(path.substring(1)));
                    }
                }
            });
            servlet.setAsyncSupported(true);
            servlet.addMapping("/*");
        });
        server.start();
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            for (int code : List.of(400, 401, 403, 429, 500, 502, 599)) {
                String path = "/" + code;
                assertThat(send(client, server.getPort(), path)).isEqualTo(code);
                assertThat(recorded.poll(5, TimeUnit.SECONDS)).isEqualTo(new RecordedIncident(path, code, null));
            }
            assertThat(send(client, server.getPort(), "/missing")).isEqualTo(404);
            assertThat(recorded.poll(5, TimeUnit.SECONDS)).isEqualTo(new RecordedIncident("/missing", 404, null));
            assertThat(send(client, server.getPort(), "/async-unavailable")).isEqualTo(503);
            assertThat(recorded.poll(5, TimeUnit.SECONDS))
                    .isEqualTo(new RecordedIncident("/async-unavailable", 503, failure));
            assertThat(send(client, server.getPort(), "/api/notification/stream?state=closed")).isEqualTo(500);
            assertThat(send(client, server.getPort(), "/api/notification/stream?state=failed")).isEqualTo(500);
            assertThat(recorded.poll(5, TimeUnit.SECONDS))
                    .isEqualTo(new RecordedIncident("/api/notification/stream", 500, writeFailure));
            assertThat(send(client, server.getPort(), "/200")).isEqualTo(200);
            assertThat(send(client, server.getPort(), "/302")).isEqualTo(302);
            assertThat(recorded.poll(250, TimeUnit.MILLISECONDS)).isNull();
        } finally {
            server.stop();
        }
    }

    private int send(HttpClient client, int port, String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5)).build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private record RecordedIncident(String path, int status, Throwable error) {}
}
