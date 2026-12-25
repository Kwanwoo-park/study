package spring.study.playground.controller;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.common.service.JwtManager;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PlaygroundControllerTest {
    @Test
    void alleyServesTheStandaloneGameWithoutLoginAndSupportsRevalidation() throws Exception {
        var jwt = mock(JwtManager.class);
        var mvc = MockMvcBuilders.standaloneSetup(new PlaygroundController(jwt)).build();
        var response = mvc.perform(get("/alley"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/html;charset=UTF-8"))
                .andExpect(content().bytes(new ClassPathResource("games/alley.html").getContentAsByteArray()))
                .andReturn().getResponse();
        mvc.perform(get("/alley/").header(HttpHeaders.IF_MODIFIED_SINCE, response.getHeader(HttpHeaders.LAST_MODIFIED)))
                .andExpect(status().isNotModified());
        verifyNoInteractions(jwt);
    }
}
