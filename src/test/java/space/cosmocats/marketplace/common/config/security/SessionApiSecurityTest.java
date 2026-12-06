package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;

import tools.jackson.databind.ObjectMapper;

import space.cosmocats.marketplace.auth.web.dto.CsrfResponse;
import space.cosmocats.marketplace.auth.web.controller.CsrfController;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;

import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

@ActiveProfiles({"test", "github"})
@WebMvcTest(controllers = {SessionApiSecurityTest.ProbeController.class, CsrfController.class},
        properties = {"GITHUB_CLIENT_ID=test-client", "GITHUB_CLIENT_SECRET=test-secret"})
@Import({ApiSecurityConfiguration.class, BrowserSecurityConfiguration.class, ApiProblemFactory.class,
        SessionApiSecurityTest.ProbeController.class})
class SessionApiSecurityTest {

    private static final String CONTEXT_PATH = "/marketplace";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    @DisplayName("Accepts an authenticated admin session for the protected API")
    void shouldAllowAdminSessionToReadProtectedApi() throws Exception {
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/reports/popular-products").contextPath(CONTEXT_PATH).session(githubSession("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string("allowed"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    @DisplayName("Rejects a USER session for administrative operations")
    void shouldKeepUserSessionForbiddenForAdminOperations() throws Exception {
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/reports/popular-products").contextPath(CONTEXT_PATH).session(githubSession("USER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @ParameterizedTest(name = "method={0}, path={1}")
    @MethodSource("writes")
    @DisplayName("Rejects session writes without a CSRF token")
    void shouldRejectSessionWritesWithoutCsrf(HttpMethod method, String path) throws Exception {
        mockMvc.perform(request(method, CONTEXT_PATH + path).contextPath(CONTEXT_PATH).session(githubSession("ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @ParameterizedTest(name = "method={0}, path={1}")
    @MethodSource("writes")
    @DisplayName("Accepts a valid CSRF token for session writes")
    void shouldAcceptRealCsrfTokenForSessionWrites(HttpMethod method, String path) throws Exception {
        var session = githubSession("ADMIN");
        CsrfResponse csrf = csrfToken(session);

        mockMvc.perform(request(method, CONTEXT_PATH + path).contextPath(CONTEXT_PATH).session(session)
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isOk())
                .andExpect(content().string("allowed"));
    }

    @Test
    @DisplayName("Rejects an incorrect CSRF token")
    void shouldRejectIncorrectCsrfToken() throws Exception {
        var session = githubSession("ADMIN");
        CsrfResponse csrf = csrfToken(session);

        mockMvc.perform(post(CONTEXT_PATH + "/api/v1/orders").contextPath(CONTEXT_PATH).session(session)
                        .header(csrf.headerName(), "incorrect-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @ParameterizedTest(name = "authorization={0}")
    @ValueSource(strings = {"Bearer invalid-token", "Bearer", "Bearer bad token", "Basic invalid"})
    @DisplayName("Rejects invalid Authorization without falling back to the admin session")
    void shouldNotFallBackToAdminSessionWhenAuthorizationIsInvalid(String authorization) throws Exception {
        when(jwtDecoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid test token"));
        var session = githubSession("ADMIN");
        Object originalContext = session.getAttribute(SPRING_SECURITY_CONTEXT_KEY);

        mockMvc.perform(post(CONTEXT_PATH + "/api/v1/orders").contextPath(CONTEXT_PATH).session(session)
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Bearer")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));

        assertThat(session.getAttribute(SPRING_SECURITY_CONTEXT_KEY)).isSameAs(originalContext);
    }

    @Test
    @DisplayName("Uses JWT roles when an admin session is also present")
    void shouldUseJwtRolesInsteadOfAdminSessionRoles() throws Exception {
        when(jwtDecoder.decode("user-token")).thenReturn(jwt("user-token", "USER"));
        var session = githubSession("ADMIN");

        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/reports/popular-products").contextPath(CONTEXT_PATH).session(session)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/reports/popular-products").contextPath(CONTEXT_PATH).session(session))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Accepts an ADMIN JWT without CSRF and preserves the session role")
    void shouldAcceptAdminJwtWithoutCsrfAndNotElevateSession() throws Exception {
        when(jwtDecoder.decode("admin-token")).thenReturn(jwt("admin-token", "ADMIN"));
        var session = githubSession("USER");
        Object originalContext = session.getAttribute(SPRING_SECURITY_CONTEXT_KEY);

        mockMvc.perform(post(CONTEXT_PATH + "/api/v1/orders").contextPath(CONTEXT_PATH).session(session)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isOk());
        assertThat(session.getAttribute(SPRING_SECURITY_CONTEXT_KEY)).isSameAs(originalContext);
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/reports/popular-products").contextPath(CONTEXT_PATH).session(session))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Returns the public catalog without creating a session")
    void shouldKeepCatalogPublicWithoutCreatingSession() throws Exception {
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/products").contextPath(CONTEXT_PATH))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
    }

    @Test
    @DisplayName("Requires GitHub login before returning a session CSRF token")
    void shouldRequireLoginToObtainSessionCsrfToken() throws Exception {
        mockMvc.perform(get(CONTEXT_PATH + "/csrf").contextPath(CONTEXT_PATH).accept("text/html"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONTEXT_PATH + "/oauth2/authorization/github"));
    }

    @Test
    @DisplayName("Rejects logout without CSRF even when a Bearer header is present")
    void shouldRejectLogoutWithoutCsrfEvenWithBearerHeader() throws Exception {
        var session = githubSession("ADMIN");
        mockMvc.perform(post(CONTEXT_PATH + "/logout").contextPath(CONTEXT_PATH).session(session)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isForbidden());
        assertThat(session.isInvalid()).isFalse();
    }

    @Test
    @DisplayName("Invalidates the session on logout and rejects its CSRF token in another session")
    void shouldInvalidateSessionOnPostLogoutAndRejectOldCsrfInAnotherSession() throws Exception {
        var session = githubSession("ADMIN");
        CsrfResponse csrf = csrfToken(session);

        mockMvc.perform(post(CONTEXT_PATH + "/logout").contextPath(CONTEXT_PATH).session(session)
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONTEXT_PATH + "/login?logout"));
        assertThat(session.isInvalid()).isTrue();
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/reports/popular-products").contextPath(CONTEXT_PATH))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(CONTEXT_PATH + "/api/v1/orders").contextPath(CONTEXT_PATH).session(githubSession("ADMIN"))
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Does not perform logout on a GET request")
    void shouldNotLogOutOnGet() throws Exception {
        var session = githubSession("ADMIN");
        mockMvc.perform(get(CONTEXT_PATH + "/logout").contextPath(CONTEXT_PATH).session(session))
                .andExpect(status().isOk());
        assertThat(session.isInvalid()).isFalse();
    }

    private CsrfResponse csrfToken(MockHttpSession session) throws Exception {
        var response = mockMvc.perform(get(CONTEXT_PATH + "/csrf").contextPath(CONTEXT_PATH).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.parameterName").value("_csrf"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andReturn().getResponse();
        return objectMapper.readValue(response.getContentAsString(), CsrfResponse.class);
    }

    private static MockHttpSession githubSession(String role) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role));
        var user = new DefaultOAuth2User(authorities, Map.of("id", 12345L, "login", "space-cat"), "id");
        var authentication = new OAuth2AuthenticationToken(user, authorities, "github");
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
        return session;
    }

    private static Jwt jwt(String value, String role) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject("test-cat").claim("roles", List.of(role)).build();
    }

    static Stream<Arguments> writes() {
        String id = "/10000000-0000-4000-8000-000000000001";
        return Stream.of(Arguments.of(HttpMethod.POST, "/api/v1/orders"),
                Arguments.of(HttpMethod.PUT, "/api/v1/products" + id),
                Arguments.of(HttpMethod.PATCH, "/api/v1/orders" + id + "/status"),
                Arguments.of(HttpMethod.DELETE, "/api/v1/categories" + id));
    }

    @RestController
    static class ProbeController {
        @RequestMapping({"/api/v1/reports/popular-products", "/api/v1/orders", "/api/v1/products", "/api/v1/products/{id}",
                "/api/v1/categories/{id}", "/api/v1/orders/{id}/status"})
        String probe() {
            return "allowed";
        }
    }
}
