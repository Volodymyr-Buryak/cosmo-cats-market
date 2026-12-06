package space.cosmocats.marketplace.common.config.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import space.cosmocats.marketplace.auth.web.controller.ProfileController;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;

@ActiveProfiles({"test", "github"})
@WebMvcTest(controllers = ProfileController.class,
        properties = {"GITHUB_CLIENT_ID=test-client", "GITHUB_CLIENT_SECRET=test-secret"})
@Import({ApiSecurityConfiguration.class, BrowserSecurityConfiguration.class,
        DocumentationSecurityConfiguration.class, ApiProblemFactory.class})
class ServiceRouteSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @ParameterizedTest(name = "path={0}")
    @ValueSource(strings = {"/", "/unknown", "/favicon.ico", "/.env", "/actuator/health", "/health", "/info",
            "/error", "/login/unknown", "/oauth2/unknown", "/oauth2/authorization/unknown", "/default-ui.js"})
    @DisplayName("Rejects unconfigured routes without creating a session")
    void shouldDenyUnconfiguredRoutesWithoutCreatingSession(String path) throws Exception {
        mockMvc.perform(get("/marketplace" + path).contextPath("/marketplace"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
        mockMvc.perform(get("/marketplace" + path).contextPath("/marketplace").with(oauth2Login()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Serves the login stylesheet and rejects unrelated static resources")
    void shouldServeOnlyRequiredLoginStylesheet() throws Exception {
        mockMvc.perform(get("/marketplace/default-ui.css").contextPath("/marketplace"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isNotBlank())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
    }

    @ParameterizedTest(name = "dispatcherType={0}")
    @EnumSource(value = DispatcherType.class, names = {"REQUEST", "FORWARD", "INCLUDE", "ASYNC"})
    @DisplayName("Rejects non-error dispatches to the error endpoint")
    void shouldNotTreatOtherDispatchTypesAsInternalError(DispatcherType dispatcherType) throws Exception {
        mockMvc.perform(get("/marketplace/error").contextPath("/marketplace")
                        .with(request -> { request.setDispatcherType(dispatcherType); return request; })
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/marketplace/api/v1/products"))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest(name = "errorStatus={0}")
    @ValueSource(ints = {404, 500})
    @DisplayName("Allows an internal error dispatch and preserves its status")
    void shouldPermitOnlyInternalErrorEndpoint(int errorStatus) throws Exception {
        mockMvc.perform(get("/marketplace/error").contextPath("/marketplace").accept(MediaType.APPLICATION_JSON)
                        .with(request -> { request.setDispatcherType(DispatcherType.ERROR); return request; })
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, errorStatus)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/marketplace/api/v1/products")
                        .requestAttr(RequestDispatcher.ERROR_MESSAGE, "canary-error-detail"))
                .andExpect(status().is(errorStatus))
                .andExpect(jsonPath("$.status").value(errorStatus))
                .andExpect(jsonPath("$.message").doesNotExist())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    @DisplayName("Requires API authentication even for an error dispatch")
    void shouldNotBypassApiAuthenticationWithErrorDispatcher() throws Exception {
        mockMvc.perform(get("/marketplace/api/v1/orders").contextPath("/marketplace")
                        .with(request -> { request.setDispatcherType(DispatcherType.ERROR); return request; }))
                .andExpect(status().isUnauthorized());
    }
}
