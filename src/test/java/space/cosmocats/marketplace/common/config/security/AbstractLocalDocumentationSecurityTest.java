package space.cosmocats.marketplace.common.config.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import org.springdoc.webmvc.ui.SwaggerConfig;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;

import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.assertj.core.api.Assertions.assertThat;

import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@ActiveProfiles("test")
@ContextConfiguration(initializers = AbstractLocalDocumentationSecurityTest.LocalProfile.class)
@WebMvcTest(controllers = ApiSecurityConfigurationTest.ProbeController.class, properties = {
        "springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true",
        "springdoc.swagger-ui.disable-swagger-default-url=true",
        "springdoc.swagger-ui.urls[0].name=Products",
        "springdoc.swagger-ui.urls[0].url=/marketplace/api-specs/product-api.yml"
})
@Import({ApiSecurityConfiguration.class, DocumentationSecurityConfiguration.class, ApiProblemFactory.class})
@ImportAutoConfiguration({SpringDocConfiguration.class, SpringDocWebMvcConfiguration.class, SwaggerConfig.class})
@EnableConfigurationProperties({SpringDocConfigProperties.class, SwaggerUiConfigProperties.class, SwaggerUiOAuthProperties.class})
abstract class AbstractLocalDocumentationSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean(name = "jwtDecoderByJwkKeySetUri")
    private JwtDecoder jwtDecoder;

    @ParameterizedTest(name = "path={0}")
    @ValueSource(strings = {"/swagger-ui/index.html", "/swagger-ui/swagger-ui.css", "/swagger-ui/swagger-ui-bundle.js",
            "/swagger-ui/swagger-ui-standalone-preset.js", "/swagger-ui/swagger-initializer.js", "/v3/api-docs",
            "/v3/api-docs.yaml", "/v3/api-docs/swagger-config", "/api-specs/product-api.yml",
            "/api-specs/category-api.yml", "/api-specs/order-api.yml", "/api-specs/report-api.yml"})
    @DisplayName("Serves local documentation through anonymous GET and HEAD requests")
    void shouldAllowAnonymousLocalDocumentation(String path) throws Exception {
        mockMvc.perform(get("/marketplace" + path).contextPath("/marketplace"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
        mockMvc.perform(head("/marketplace" + path).contextPath("/marketplace"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Retains the standard Swagger UI entry point")
    void shouldKeepStandardSwaggerEntryPoint() throws Exception {
        mockMvc.perform(get("/marketplace/swagger-ui.html").contextPath("/marketplace"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/marketplace/swagger-ui/index.html")));
    }

    @Test
    @DisplayName("Serves the standard Swagger UI without custom authentication controls")
    void shouldServeStandardSwaggerWithoutCustomAuthenticationControls() throws Exception {
        mockMvc.perform(get("/marketplace/swagger-ui/index.html").contextPath("/marketplace"))
                .andExpect(content().string(containsString("swagger-initializer.js")))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("marketplace.js", "github-login", "data-github-enabled"));
        mockMvc.perform(get("/marketplace/v3/api-docs/swagger-config").contextPath("/marketplace"))
                .andExpect(jsonPath("$.urls[0].url").value("/marketplace/api-specs/product-api.yml"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("clientSecret", "client-secret", "GITHUB_CLIENT_SECRET"));
    }

    @Test
    @DisplayName("Rejects writes to documentation even with a valid CSRF token")
    void shouldDenyDocumentationWritesEvenWithCsrf() throws Exception {
        mockMvc.perform(post("/marketplace/api-specs/product-api.yml").contextPath("/marketplace").with(csrf()))
                .andExpect(status().isForbidden());
    }

    public static class LocalProfile implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.getEnvironment().addActiveProfile("local");
        }
    }
}
