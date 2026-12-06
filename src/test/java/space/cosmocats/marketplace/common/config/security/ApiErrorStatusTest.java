package space.cosmocats.marketplace.common.config.security;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import static org.assertj.core.api.Assertions.assertThat;

import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@ActiveProfiles("test")
@WebMvcTest(ApiErrorStatusTest.ProbeController.class)
@Import({ApiSecurityConfiguration.class, ApiErrorStatusTest.ProbeController.class, ApiProblemFactory.class})
class ApiErrorStatusTest {

    private static final String CONTEXT_PATH = "/marketplace";
    private static final String ID_PATH = "/10000000-0000-4000-8000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @ParameterizedTest(name = "method={0}, path={1}")
    @MethodSource("protectedRequests")
    @DisplayName("Applies CSRF and authentication rules to anonymous requests")
    void shouldRejectAnonymousRequestsAccordingToCsrfAndAuthentication(HttpMethod method, String path) throws Exception {
        int expectedStatus = (method == HttpMethod.GET) ? 401 : 403;
        mockMvc.perform(apiRequest(method, path))
                .andExpect(status().is(expectedStatus))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(result -> {
                    if (method == HttpMethod.GET) {
                        assertThat(result.getRequest().getSession(false)).isNull();
                    }
                });

        verifyNoInteractions(jwtDecoder);
    }

    @Test
    @DisplayName("Requires authentication for an anonymous write with valid CSRF")
    void shouldStillRequireAuthenticationForAnonymousWriteWithValidCsrf() throws Exception {
        mockMvc.perform(apiRequest(HttpMethod.POST, "/api/v1/orders").with(csrf().asHeader()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));

        verifyNoInteractions(jwtDecoder);
    }

    @ParameterizedTest(name = "method={0}, path={1}")
    @MethodSource("protectedRequests")
    @DisplayName("Returns HTTP 401 for a rejected token")
    void shouldReturnUnauthorizedForRejectedToken(HttpMethod method, String path) throws Exception {
        when(jwtDecoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid test token"));

        mockMvc.perform(apiRequest(method, path).header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("error=\"invalid_token\"")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @ParameterizedTest(name = "method={0}, path={1}")
    @MethodSource("adminRequests")
    @DisplayName("Returns HTTP 403 for a USER calling an administrative route")
    void shouldReturnForbiddenForUserWithoutAdminRole(HttpMethod method, String path) throws Exception {
        when(jwtDecoder.decode("user-token")).thenReturn(token("user-token", "USER"));

        mockMvc.perform(apiRequest(method, path).header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                .andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("error=\"insufficient_scope\"")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @ParameterizedTest(name = "method={0}, path={1}")
    @MethodSource("protectedRequests")
    @DisplayName("Accepts an ADMIN JWT without a CSRF token")
    void shouldAllowAdminWithoutCsrfToken(HttpMethod method, String path) throws Exception {
        when(jwtDecoder.decode("admin-token")).thenReturn(token("admin-token", "ADMIN"));

        mockMvc.perform(apiRequest(method, path).header(HttpHeaders.AUTHORIZATION, "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(content().string("allowed"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
    }

    @ParameterizedTest(name = "accept={0}")
    @ValueSource(strings = {"application/json", "text/html"})
    @DisplayName("Does not redirect an anonymous API request to GitHub")
    void shouldNotRedirectBrowserWithoutToken(String accept) throws Exception {
        mockMvc.perform(apiRequest(HttpMethod.GET, "/api/v1/orders").accept(accept))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @ParameterizedTest(name = "accept={0}")
    @ValueSource(strings = {"application/json", "text/html"})
    @DisplayName("Does not redirect an API request with insufficient authority")
    void shouldNotRedirectBrowserWithInsufficientRole(String accept) throws Exception {
        when(jwtDecoder.decode("user-token")).thenReturn(token("user-token", "USER"));

        mockMvc.perform(apiRequest(HttpMethod.GET, "/api/v1/reports/popular-products").accept(accept)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer user-token"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    static Stream<Arguments> adminRequests() {
        return protectedRequests()
                .filter(arguments -> arguments.get()[0] != HttpMethod.GET
                        || !arguments.get()[1].toString().startsWith("/api/v1/orders"))
                .filter(arguments -> !(arguments.get()[0] == HttpMethod.POST
                && arguments.get()[1].equals("/api/v1/orders")));
    }

    static Stream<Arguments> protectedRequests() {
        return Stream.of(
                Arguments.of(HttpMethod.GET, "/api/v1/orders"),
                Arguments.of(HttpMethod.GET, "/api/v1/orders" + ID_PATH),
                Arguments.of(HttpMethod.GET, "/api/v1/reports/popular-products"),
                Arguments.of(HttpMethod.POST, "/api/v1/products"),
                Arguments.of(HttpMethod.PUT, "/api/v1/products" + ID_PATH),
                Arguments.of(HttpMethod.DELETE, "/api/v1/products" + ID_PATH),
                Arguments.of(HttpMethod.POST, "/api/v1/categories"),
                Arguments.of(HttpMethod.PUT, "/api/v1/categories" + ID_PATH),
                Arguments.of(HttpMethod.DELETE, "/api/v1/categories" + ID_PATH),
                Arguments.of(HttpMethod.POST, "/api/v1/orders"),
                Arguments.of(HttpMethod.PATCH, "/api/v1/orders" + ID_PATH + "/status"),
                Arguments.of(HttpMethod.DELETE, "/api/v1/orders" + ID_PATH));
    }

    private static MockHttpServletRequestBuilder apiRequest(HttpMethod method, String path) {
        return request(method, CONTEXT_PATH + path).contextPath(CONTEXT_PATH);
    }

    private static Jwt token(String value, String role) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject("test-cat")
                .claim("roles", List.of(role)).build();
    }

    @RestController
    static class ProbeController {

        @RequestMapping({"/api/v1/orders", "/api/v1/orders/{id}", "/api/v1/orders/{id}/status",
                "/api/v1/reports/popular-products", "/api/v1/products", "/api/v1/products/{id}",
                "/api/v1/categories", "/api/v1/categories/{id}"})
        String probe() {
            return "allowed";
        }
    }
}
