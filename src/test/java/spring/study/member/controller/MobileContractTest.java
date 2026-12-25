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
    void mobileExamplesMatchSerializedServerObjects() throws Exception {
        var task=new spring.study.studio.social.RoomCollaboration.Task(19L,"요약","회원",null,
                false,true,false,7L,"OPEN",5L,0L);
        var room=new spring.study.studio.social.RoomCollaboration.Details(null,false,
                java.util.List.of(new spring.study.studio.social.RoomAccess.Person(7L,"회원")),
                java.util.List.of(task),java.util.List.of(),2L,null,false);
        var memo=new spring.study.memo.dto.MemoResponseDto(4L,"회의","기록",spring.study.memo.entity.MemoColor.MINT,
                false,3L,null,null,false,false);
        var time=java.time.LocalDateTime.of(2026,12,18,10,0);
        var target=new spring.study.notification.dto.NotificationRealtimeEvent(1L,7L,"할 일 배정","UNREAD","TASK",
                "team",time,time,null,null,"19");
        var mapper=new ObjectMapper().findAndRegisterModules()
                .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var spec=paths();
        for (var entry:Map.of("/api/studio/rooms/{code}",room,"/api/studio/notes/{id}",memo,
                "/api/mobile/push/notifications/{id}",target).entrySet()) {
            var expected=spec.required(entry.getKey()).at("/get/responses/200/content/application~1json/example");
            assertThat(mapper.readTree(mapper.writeValueAsBytes(entry.getValue()))).as(entry.getKey()).isEqualTo(expected);
        }
    }

    @Test
    void advertisedRoutesMatchSpringMethodsAndParameters() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(
                mock(MemberApiController.class), mock(MobileReadController.class),
                mock(MobileAuthController.class), mock(AdminApiController.class),
                mock(TodoApiController.class), mock(BugReportController.class), mock(MemoApiController.class),
                mock(spring.study.account.controller.AccountApiController.class),
                mock(spring.study.board.controller.BoardPaymentController.class),
                mock(spring.study.studio.social.MeetingActions.class),
                mock(spring.study.notification.controller.NotificationApiController.class),
                mock(spring.study.studio.activity.ActivityController.class),
                mock(spring.study.studio.project.ProjectController.class),
                mock(spring.study.studio.project.TemplateController.class),
                mock(spring.study.studio.work.Workspace.class),
                mock(spring.study.studio.work.NoteEndpoints.class),
                mock(spring.study.studio.social.CommunityActions.class),
                mock(spring.study.studio.social.PostActions.class),
                mock(spring.study.studio.roof.RoofEndpoints.class),
                mock(spring.study.studio.roof.CinemaEndpoints.class),
                mock(spring.study.studio.ops.Operations.class),
                mock(spring.study.studio.video.VideoActions.class),
                mock(spring.study.studio.roof.SeasonActions.class),
                mock(spring.study.studio.StudioPage.class),
                mock(spring.study.organizer.OrganizerController.class),
                mock(PersonalHubController.class), mock(RecommendationController.class), mock(DeviceSessionController.class),
                mock(spring.study.chat.client.ClientController.class), mock(spring.study.chat.client.ChatFiles.class),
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
