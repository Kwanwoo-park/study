package spring.study.playground.controller;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.common.service.JwtManager;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PlaygroundControllerTest {
    @ParameterizedTest
    @ValueSource(strings = {"alley", "sauna"})
    void servesStandaloneGameWithoutLoginAndSupportsRevalidation(String game) throws Exception {
        JwtManager jwt = mock(JwtManager.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PlaygroundController(jwt)).build();
        MockHttpServletResponse response = mvc.perform(get("/" + game))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/html;charset=UTF-8"))
                .andExpect(content().bytes(new ClassPathResource("games/" + game + ".html").getContentAsByteArray()))
                .andReturn().getResponse();
        mvc.perform(get("/" + game + "/").header(HttpHeaders.IF_MODIFIED_SINCE, response.getHeader(HttpHeaders.LAST_MODIFIED)))
                .andExpect(status().isNotModified());
        verifyNoInteractions(jwt);
    }
}
