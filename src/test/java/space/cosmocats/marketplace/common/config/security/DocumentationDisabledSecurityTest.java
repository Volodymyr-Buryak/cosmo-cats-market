package space.cosmocats.marketplace.common.config.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.core.env.Environment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@ActiveProfiles({"test", "prod"})
@WebMvcTest(controllers = ApiSecurityConfigurationTest.ProbeController.class)
@Import({ApiSecurityConfiguration.class, DocumentationSecurityConfiguration.class, ApiProblemFactory.class})
class DocumentationDisabledSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Environment environment;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @ParameterizedTest(name = "path={0}")
    @ValueSource(strings = {"/swagger-ui.html", "/swagger-ui/index.html", "/swagger-ui/swagger-initializer.js",
            "/swagger-ui/swagger-ui-bundle.js", "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config",
            "/api-specs/product-api.yml", "/api-specs/category-api.yml", "/api-specs/order-api.yml", "/api-specs/report-api.yml"})
    @DisplayName("Rejects documentation outside local regardless of authentication")
    void shouldDenyDocumentationOutsideLocalRegardlessOfAuthentication(String path) throws Exception {
        mockMvc.perform(get("/marketplace" + path).contextPath("/marketplace"))
                .andExpect(status().isForbidden());
        mockMvc.perform(head("/marketplace" + path).contextPath("/marketplace").with(jwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Keeps generated documentation disabled by default")
    void shouldKeepSpringdocDisabledByDefault() {
        assertThat(environment.getProperty("springdoc.api-docs.enabled", Boolean.class)).isFalse();
        assertThat(environment.getProperty("springdoc.swagger-ui.enabled", Boolean.class)).isFalse();
    }
}
