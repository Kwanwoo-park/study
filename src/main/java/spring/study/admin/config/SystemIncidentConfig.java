package spring.study.admin.config;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.catalina.AccessLog;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ValveBase;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.webmvc.error.ErrorAttributes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.util.DisconnectedClientHelper;
import spring.study.admin.facade.SystemIncidentFacade;

import java.io.IOException;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SystemIncidentConfig {
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> systemIncidentAccessLog(
            ObjectProvider<SystemIncidentFacade> incidents, ObjectProvider<ErrorAttributes> errors) {
        return factory -> factory.addEngineValves(new IncidentAccessLog(incidents, errors));
    }

    @Slf4j
    private static final class IncidentAccessLog extends ValveBase implements AccessLog {
        private final ObjectProvider<SystemIncidentFacade> incidents;
        private final ObjectProvider<ErrorAttributes> errors;

        private IncidentAccessLog(ObjectProvider<SystemIncidentFacade> incidents, ObjectProvider<ErrorAttributes> errors) {
            super(true);
            this.incidents = incidents;
            this.errors = errors;
        }

        @Override
        public void invoke(Request request, Response response) throws IOException, ServletException {
            getNext().invoke(request, response);
        }

        @Override
        public void log(Request request, Response response, long elapsedNanos) {
            if (response == null) return;
            int status = response.getStatus();
            if (status < 400 || status >= 600) return;

            try {
                HttpServletRequest servletRequest = request == null ? null : request.getRequest();
                ErrorAttributes attributes = errors.getIfAvailable();
                Throwable error = servletRequest == null || attributes == null
                        ? null : attributes.getError(new ServletWebRequest(servletRequest));
                if (status == HttpStatus.INTERNAL_SERVER_ERROR.value() && isClosedNotificationStream(servletRequest, error)) return;
                incidents.getObject().record(servletRequest, status, error);
            } catch (RuntimeException error) {
                log.error("서버 장애 기록 저장 실패 (status={})", status, error);
            }
        }

        private boolean isClosedNotificationStream(HttpServletRequest request, Throwable error) {
            if (request == null || !"GET".equals(request.getMethod())
                    || !(request.getContextPath() + "/api/notification/stream").equals(request.getRequestURI())) return false;
            // Classify the original write failure when Spring's response wrapper supplies it.
            if (error instanceof AsyncRequestNotUsableException && error.getCause() != null) error = error.getCause();
            return DisconnectedClientHelper.isClientDisconnectedException(error);
        }

        @Override
        public void setRequestAttributesEnabled(boolean enabled) {
            // The application resolves IP addresses using its configured trusted proxies.
        }

        @Override
        public boolean getRequestAttributesEnabled() {
            return false;
        }
    }
}
