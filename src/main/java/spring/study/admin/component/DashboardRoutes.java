package spring.study.admin.component;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPattern;

import java.util.List;
import java.util.Objects;

/** Only publish registered path templates. Stored request URIs can contain private values. */
@Component
public class DashboardRoutes implements SmartInitializingSingleton {
    private final ObjectProvider<RequestMappingHandlerMapping> mapping;
    private List<PathPattern> routes = List.of();

    public DashboardRoutes(@Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mapping) {
        this.mapping = mapping;
    }

    @Override
    public void afterSingletonsInstantiated() {
        RequestMappingHandlerMapping handlers = mapping.getIfAvailable();
        if (handlers == null) return;
        routes = handlers.getHandlerMethods().keySet().stream()
                .map(RequestMappingInfo::getPathPatternsCondition)
                .filter(Objects::nonNull)
                .flatMap(condition -> condition.getPatterns().stream())
                .distinct().sorted(PathPattern.SPECIFICITY_COMPARATOR).toList();
    }

    public String template(String path) {
        try {
            PathContainer parsed = PathContainer.parsePath(path);
            for (PathPattern route : routes) {
                if (route.matches(parsed)) return route.getPatternString();
            }
        } catch (IllegalArgumentException malformedUri) {
            // Malformed paths can trigger an incident before a controller is selected.
        }
        return "미등록 경로";
    }
}
