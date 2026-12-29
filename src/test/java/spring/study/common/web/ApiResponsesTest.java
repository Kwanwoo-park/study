package spring.study.common.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponsesTest {
    @Test
    void keepsNullableFieldsAndDoesNotModifyTheOriginalMap() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("lastReadId", null);

        ResponseEntity<Map<String, Object>> response = ApiResponses.ok(fields);

        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).containsEntry("result", 10L).containsEntry("lastReadId", null);
        assertThat(fields).doesNotContainKey("result");
    }

    @Test
    void preservesExplicitResultsAndDefaultsErrorsToANegativeResult() {
        assertThat(ApiResponses.ok(Map.of("result", "room-id")).getBody()).containsEntry("result", "room-id");
        assertThat(ApiResponses.ok(Map.of("result", 0L)).getBody()).containsEntry("result", 0L);
        assertThat(ApiResponses.badRequest(Map.of("result", -99)).getBody()).containsEntry("result", -99);

        ResponseEntity<Map<String, Object>> failure = ApiResponses.status(
                HttpStatus.SERVICE_UNAVAILABLE, Map.of("message", "잠시 후 다시 시도해 주세요"));
        assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(failure.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(failure.getBody()).containsEntry("result", -10L);
    }

    @Test
    void compactPagesKeepEndpointSpecificFieldsAndResultCounts() {
        PageImpl<String> page = new PageImpl<>(List.of("second"), PageRequest.of(1, 1), 3);
        Map<String, Object> report = ApiResponses.page(page, Map.of("result", page.getTotalElements(), "size", page.getSize())).getBody();
        assertThat(report).containsExactlyInAnyOrderEntriesOf(Map.of(
                "result", 3L, "list", List.of("second"), "page", 1, "size", 1, "totalPages", 3, "totalElements", 3L));
        assertThat(ApiResponses.page(page, Map.of("hasNext", page.hasNext())).getBody())
                .containsEntry("result", 10L).containsEntry("hasNext", true).doesNotContainKeys("size", "hasPrevious");
    }

    @Test
    void pageMetadataAndContentStayAtTheTopLevel() {
        PageImpl<String> page = new PageImpl<>(List.of("first"), PageRequest.of(0, 1), 2);
        ResponseEntity<ApiResponses.Payload<PageImpl<String>>> response = ApiResponses.object(page);
        JsonNode json = new ObjectMapper().valueToTree(response.getBody());

        assertThat(json.path("result").asLong()).isEqualTo(10);
        assertThat(json.path("totalPages").asInt()).isEqualTo(2);
        assertThat(json.at("/content/0").asText()).isEqualTo("first");
        assertThat(json.has("fields")).isFalse();
    }
}
