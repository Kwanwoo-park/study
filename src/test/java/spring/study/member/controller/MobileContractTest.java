package spring.study.member.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import spring.study.admin.controller.AdminApiController;
import spring.study.chat.controller.ChatApiController;
import spring.study.jwt.controller.DeviceSessionController;
import spring.study.jwt.controller.MobileAuthController;
import spring.study.member.dto.MobileCapabilities;
import spring.study.memo.controller.MemoApiController;
import spring.study.notification.controller.MobilePushController;
import spring.study.recommendation.controller.RecommendationController;
import spring.study.report.controller.BugReportController;
import spring.study.todo.controller.TodoApiController;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MobileContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode paths() throws IOException {
        return JSON.readTree(Path.of("docs/mobile.openapi.json").toFile()).required("paths");
    }

    static ResultMatcher example(String path) throws IOException {
        var expected = paths().required(path).at("/get/responses/200/content/application~1json/example");
        assertThat(expected.isMissingNode()).as(path).isFalse();
        return result -> assertThat(JSON.readTree(result.getResponse().getContentAsByteArray())).as(path).isEqualTo(expected);
    }

    @Test
    void advertisedRoutesMatchSpringMethodsAndParameters() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(
                mock(MobileReadController.class), mock(MobileAuthController.class), mock(AdminApiController.class),
                mock(TodoApiController.class), mock(BugReportController.class), mock(MemoApiController.class),
                mock(spring.study.account.controller.AccountApiController.class),
                mock(spring.study.studio.work.Workspace.class),
                mock(spring.study.studio.work.SharedNotes.class),
                mock(spring.study.studio.social.CommunityActions.class),
                mock(spring.study.studio.social.PostActions.class),
                mock(spring.study.studio.roof.RoofActions.class),
                mock(spring.study.studio.roof.Cinema.class),
                mock(spring.study.studio.ops.Operations.class),
                mock(spring.study.studio.video.VideoActions.class),
                mock(spring.study.studio.roof.SeasonActions.class),
                mock(spring.study.studio.StudioPage.class),
                mock(spring.study.organizer.OrganizerController.class),
                mock(PersonalHubController.class), mock(RecommendationController.class), mock(DeviceSessionController.class),
                mock(MobilePushController.class), mock(ChatApiController.class)).build();
        var mappings = mvc.getDispatcherServlet().getWebApplicationContext().getBean(RequestMappingHandlerMapping.class);
        var handlers = new HashMap<String, HandlerMethod>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            for (var method : mapping.getMethodsCondition().getMethods()) {
                for (var path : mapping.getPatternValues()) handlers.put(method.name() + " " + path, handler);
            }
        });

        var features = new HashSet<String>();
        paths().properties().forEach(route -> route.getValue().properties().forEach(operation -> {
            String key = operation.getKey().toUpperCase(java.util.Locale.ROOT) + " " + route.getKey();
            var spec = operation.getValue();
            spec.path("x-mobile-features").forEach(feature -> features.add(feature.asText()));
            var handler = handlers.get(key);
            assertThat(handler).as(key).isNotNull();
            Map<String, Boolean> params = new HashMap<>();
            for (var param : handler.getMethod().getParameters()) {
                var query = param.getAnnotation(RequestParam.class);
                if (query == null) continue;
                String name = query.name().isBlank() ? query.value() : query.name();
                params.put(name.isBlank() ? param.getName() : name,
                        query.required() && query.defaultValue().equals(ValueConstants.DEFAULT_NONE));
            }
            var documented = new HashMap<String, Boolean>();
            for (var param : spec.path("parameters")) {
                if (param.path("in").asText().equals("query")) {
                    documented.put(param.required("name").asText(), param.path("required").asBoolean());
                }
            }
            assertThat(params).as(key).isEqualTo(documented);
        }));
        assertThat(MobileCapabilities.CURRENT.features()).containsExactlyInAnyOrderElementsOf(features);
    }
}
