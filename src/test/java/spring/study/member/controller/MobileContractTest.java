package spring.study.member.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import spring.study.admin.controller.AdminApiController;
import spring.study.chat.controller.ChatApiController;
import spring.study.chat.controller.ChatRoomDetailsController;
import spring.study.common.web.ApiResponses;
import spring.study.jwt.controller.DeviceSessionController;
import spring.study.jwt.controller.MobileAuthController;
import spring.study.member.dto.MobileCapabilities;
import spring.study.memo.controller.MemoApiController;
import spring.study.memo.dto.MemoResponseDto;
import spring.study.notification.controller.MobilePushController;
import spring.study.notification.dto.NotificationRealtimeEvent;
import spring.study.recommendation.controller.RecommendationController;
import spring.study.report.controller.BugReportController;
import spring.study.studio.social.RoomCollaboration;
import spring.study.todo.controller.TodoApiController;

import java.io.IOException;
import java.lang.reflect.Parameter;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MobileContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode paths() throws IOException {
        return JSON.readTree(Path.of("docs/mobile.openapi.json").toFile()).required("paths");
    }

    static ResultMatcher example(String path) throws IOException {
        JsonNode expected = paths().required(path).at("/get/responses/200/content/application~1json/example");
        assertThat(expected.isMissingNode()).as(path).isFalse();
        return result -> assertThat(JSON.readTree(result.getResponse().getContentAsByteArray())).as(path).isEqualTo(expected);
    }

    @Test
    void mobileExamplesMatchSerializedServerObjects() throws Exception {
        RoomCollaboration.Task task = new RoomCollaboration.Task(19L,"요약","회원",null,
                false,true,false,7L,"OPEN",5L,0L);
        RoomCollaboration.Details room = new RoomCollaboration.Details(null,false,
                java.util.List.of(new spring.study.studio.social.RoomAccess.Person(7L,"회원")),
                java.util.List.of(task),java.util.List.of(),2L,null,false);
        MemoResponseDto memo = new MemoResponseDto(4L,"회의","기록",spring.study.memo.entity.MemoColor.MINT,
                false,3L,null,null,false,false);
        LocalDateTime time = LocalDateTime.of(2026,12,18,10,0);
        NotificationRealtimeEvent target = new NotificationRealtimeEvent(1L,7L,"할 일 배정","UNREAD","TASK",
                "team",time,time,null,null,"19");
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
                .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        JsonNode spec = paths();
        for (Map.Entry<String, Record> entry : Map.of("/api/studio/rooms/{code}",room,"/api/studio/notes/{id}", ApiResponses.payload(memo),
                "/api/mobile/push/notifications/{id}", ApiResponses.payload(target)).entrySet()) {
            JsonNode expected = spec.required(entry.getKey()).at("/get/responses/200/content/application~1json/example");
            assertThat(mapper.readTree(mapper.writeValueAsBytes(entry.getValue()))).as(entry.getKey()).isEqualTo(expected);
        }
    }

    @Test
    void advertisedRoutesMatchSpringMethodsAndParameters() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                mock(MemberApiController.class), mock(MobileReadController.class),
                mock(MobileAuthController.class), mock(AdminApiController.class),
                mock(TodoApiController.class), mock(BugReportController.class), mock(MemoApiController.class),
                mock(spring.study.account.controller.AccountApiController.class),
                mock(spring.study.activity.ActivityInsightsController.class),
                mock(spring.study.admin.controller.AdminRecoveryController.class),
                mock(spring.study.admin.controller.MobileAdminController.class),
                mock(spring.study.payment.PaymentController.class),
                mock(spring.study.recommendation.controller.MobileRecommendationController.class),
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
                mock(MobilePushController.class), mock(ChatApiController.class), mock(ChatRoomDetailsController.class)).build();
        RequestMappingHandlerMapping mappings = mvc.getDispatcherServlet()
                .getWebApplicationContext().getBean(RequestMappingHandlerMapping.class);
        // The HTML and native catalogs share the path and HTTP method but have different query parameters.
        Map<String, Set<Map<String, Boolean>>> handlers = new HashMap<>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            Map<String, Boolean> params = new HashMap<>();
            mapping.getParamsCondition().getExpressions().stream()
                    .filter(expression -> !expression.isNegated())
                    .forEach(expression -> params.put(expression.getName(), true));
            for (Parameter param : handler.getMethod().getParameters()) {
                RequestParam query = param.getAnnotation(RequestParam.class);
                if (query == null) continue;
                String name = query.name().isBlank() ? query.value() : query.name();
                params.put(name.isBlank() ? param.getName() : name,
                        query.required() && query.defaultValue().equals(ValueConstants.DEFAULT_NONE));
            }
            for (RequestMethod method : mapping.getMethodsCondition().getMethods()) {
                for (String path : mapping.getPatternValues()) {
                    handlers.computeIfAbsent(method.name() + " " + path, ignored -> new HashSet<>()).add(params);
                }
            }
        });

        HashSet<String> features = new HashSet<>();
        paths().properties().forEach(route -> route.getValue().properties().forEach(operation -> {
            String key = operation.getKey().toUpperCase(java.util.Locale.ROOT) + " " + route.getKey();
            JsonNode spec = operation.getValue();
            spec.path("x-mobile-features").forEach(feature -> features.add(feature.asText()));
            HashMap<String, Boolean> documented = new HashMap<>();
            for (JsonNode param : spec.path("parameters")) {
                if (param.path("in").asText().equals("query")) {
                    documented.put(param.required("name").asText(), param.path("required").asBoolean());
                }
            }
            assertThat(handlers.get(key)).as(key).contains(documented);
        }));
        assertThat(MobileCapabilities.CURRENT.features()).containsExactlyInAnyOrderElementsOf(features);
    }
}
