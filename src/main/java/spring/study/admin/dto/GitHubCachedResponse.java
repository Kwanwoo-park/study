package spring.study.admin.dto;

import org.springframework.http.HttpHeaders;
import tools.jackson.databind.JsonNode;

import java.time.Instant;

public record GitHubCachedResponse(JsonNode body, HttpHeaders headers, Instant fetchedAt) { }
