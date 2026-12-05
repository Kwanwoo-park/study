package spring.study.admin.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import spring.study.admin.config.GitHubHistoryConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GitHubHistoryServiceTest {
    private static final String API = "https://api.github.com/repos/test-owner/test-repo/";

    private RestTemplate client;
    private MockRestServiceServer github;

    @BeforeEach
    void setUp() {
        client = new GitHubHistoryConfig().gitHubHistoryRestTemplate();
        github = MockRestServiceServer.bindTo(client).build();
    }

    @Test
    void readsCommitHistoryAndNextPage() {
        github.expect(requestTo(API + "commits?per_page=20&sha=main&page=1"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
                .andRespond(withSuccess("""
                        [{"sha":"827efc6d56897b048c772eb4087f854f46256132","commit":{"message":"Update docs",
                        "author":{"name":"Contributor","date":"2026-12-01T10:00:00Z"},
                        "committer":{"date":"2026-12-01T11:00:00Z"}}}]
                        """, MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.LINK, "<https://api.github.com/repositories/123/commits?page=2>; rel=\"next\""));

        var response = new GitHubHistoryService(client, "test-owner", "test-repo", "main", "test-token").commits(1);

        assertThat(response.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.message()).isEqualTo("Update docs");
            assertThat(entry.committedAt()).isEqualTo("2026-12-01T11:00:00Z");
        });
        assertThat(response.nextCursor()).isEqualTo("2");
        github.verify();
    }

    @Test
    void readsPushHistoryForAPublicRepositoryWithoutAnAuthorizationHeader() {
        github.expect(requestTo(API + "activity?per_page=20&ref=main&direction=desc"))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess("""
                        [{"id":42,"push_type":"normal","pusher":{"login":"contributor"},
                        "pushed_at":"2026-12-01T11:00:00Z","ref":"refs/heads/main"}]
                        """, MediaType.valueOf("application/vnd.github+json"))
                        .header(HttpHeaders.LINK, "<https://api.github.com/repositories/123/activity?after=cursor%2B1>; rel=\"next\""));

        var response = new GitHubHistoryService(client, "test-owner", "test-repo", "main", "").activity("");

        assertThat(response.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.id()).isEqualTo("42");
            assertThat(entry.actor()).isEqualTo("contributor");
            assertThat(entry.pushedAt()).isEqualTo("2026-12-01T11:00:00Z");
        });
        assertThat(response.nextCursor()).isEqualTo("after:cursor+1");
        github.verify();
    }
}
