package spring.study.common.component;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import spring.study.member.entity.Member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitWebConfig(StaticResourceHandlingTest.Config.class)
class StaticResourceHandlingTest {
    @Autowired private WebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void servesTheBrowserFavicon() throws Exception {
        var response = mvc.perform(get("/favicon.ico").accept("image/*"))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertThat(response.getContentType()).startsWith("image/");
        assertThat(response.getContentAsByteArray()).startsWith((byte) 0, (byte) 0, (byte) 1, (byte) 0);
    }

    @Test
    void servesTheRetirementScriptAtThePreviouslyRegisteredServiceWorkerUrl() throws Exception {
        var response = mvc.perform(get("/service-worker.js").header("Service-Worker", "script"))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertThat(response.getContentType()).contains("javascript");
        assertThat(response.getContentAsString()).contains("self.registration.unregister()");
    }

    @Test
    void legacyDefaultProfileUsesTheSameAssetFromEveryPage() throws Exception {
        var member = Member.builder().profile("KakaoTalk_Photo_2023-04-14-21-36-15.jpeg").build();

        assertThat(member.getProfile()).isEqualTo(Member.DEFAULT_PROFILE);
        var response = mvc.perform(get(member.getProfile()).accept("image/*"))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        assertThat(response.getContentType()).startsWith("image/");
    }

    @Test
    void missingStaticAssetReturns404() throws Exception {
        mvc.perform(get("/img/missing-test-icon.ico").accept("image/*"))
                .andExpect(status().isNotFound());

    }

    @Test
    void unsupportedMethodReturns405WithAllowedMethods() throws Exception {
        mvc.perform(post("/favicon.ico"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists("Allow"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import(GlobalExceptionHandler.class)
    static class Config implements WebMvcConfigurer {
        @Override
        public void addResourceHandlers(ResourceHandlerRegistry registry) {
            registry.addResourceHandler("/**").addResourceLocations("classpath:/static/");
        }
    }
}
