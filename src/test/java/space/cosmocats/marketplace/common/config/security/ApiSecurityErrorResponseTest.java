package space.cosmocats.marketplace.common.config.security;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.server.resource.BearerTokenErrors;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;

import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@ActiveProfiles("test")
@WebMvcTest(ApiSecurityErrorResponseTest.ProbeController.class)
@Import({ApiSecurityConfiguration.class, ApiSecurityErrorResponseTest.ProbeController.class, ApiProblemFactory.class})
@ExtendWith(OutputCaptureExtension.class)
@Isolated("Captures output to verify that authentication secrets are not logged")
class ApiSecurityErrorResponseTest {

    private static final String CONTEXT_PATH = "/marketplace";
    private static final String TOKEN = "canary-access-token-4-9";
    private static final String QUERY_SECRET = "canary-query-secret-4-9";
    private static final String CLIENT_SECRET = "canary-client-secret-4-9";
    private static final String SENSITIVE_MESSAGE = TOKEN + " " + CLIENT_SECRET;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @ParameterizedTest(name = "accept={0}")
    @ValueSource(strings = {"application/json", "text/html"})
    @DisplayName("Returns the unauthorized problem response regardless of Accept")
    void shouldReturnUnauthorizedProblemRegardlessOfAccept(String accept) throws Exception {
        expectProblem(mockMvc.perform(apiRequest("/api/v1/reports/popular-products").accept(accept)), 401, "unauthorized",
                "/api/v1/reports/popular-products", "Unauthorized", "A valid Bearer token is required to access this resource.")
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")));
    }

    @Test
    @DisplayName("Hides decoder details in the response, headers, and logs")
    void shouldHideDecoderDetailsInResponseHeadersAndLogs(CapturedOutput output) throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenThrow(new BadJwtException(SENSITIVE_MESSAGE));

        var result = expectProblem(mockMvc.perform(authenticatedRequest("/api/v1/reports/popular-products")
                        .queryParam("diagnostic", QUERY_SECRET).header("X-Client-Secret", CLIENT_SECRET)),
                401, "unauthorized", "/api/v1/reports/popular-products", "Unauthorized",
                "A valid Bearer token is required to access this resource.")
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("error=\"invalid_token\"")));

        assertNoSecrets(result, output);
    }

    @Test
    @DisplayName("Returns a forbidden problem without exposing token claims")
    void shouldReturnForbiddenProblemWithoutTokenClaims(CapturedOutput output) throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenReturn(token("USER"));

        var result = expectProblem(mockMvc.perform(authenticatedRequest("/api/v1/reports/popular-products")), 403, "forbidden",
                "/api/v1/reports/popular-products", "Forbidden", "You do not have permission to access this resource.")
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("error=\"insufficient_scope\"")));

        assertNoSecrets(result, output);
    }

    @Test
    @DisplayName("Localizes the unauthorized problem response")
    void shouldLocalizeUnauthorizedProblem() throws Exception {
        expectProblem(mockMvc.perform(apiRequest("/api/v1/reports/popular-products").header(HttpHeaders.ACCEPT_LANGUAGE, "uk")),
                401, "unauthorized", "/api/v1/reports/popular-products", "Не авторизовано",
                "Потрібен дійсний Bearer-токен для доступу до цього ресурсу.");
    }

    @Test
    @DisplayName("Localizes the forbidden problem response")
    void shouldLocalizeForbiddenProblem() throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenReturn(token("USER"));

        expectProblem(mockMvc.perform(authenticatedRequest("/api/v1/reports/popular-products")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "uk")),
                403, "forbidden", "/api/v1/reports/popular-products", "Доступ заборонено",
                "У вас немає прав для доступу до цього ресурсу.");
    }

    @Test
    @DisplayName("Sanitizes access-denied exceptions raised by MVC handlers")
    void shouldSanitizeAccessDeniedExceptionFromMvc(CapturedOutput output) throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenReturn(token("USER"));

        var result = expectProblem(mockMvc.perform(authenticatedRequest("/api/security/denied")), 403,
                "forbidden", "/api/security/denied", "Forbidden",
                "You do not have permission to access this resource.");

        assertNoSecrets(result, output);
    }

    @Test
    @DisplayName("Sanitizes authentication exceptions raised by MVC handlers")
    void shouldSanitizeAuthenticationExceptionFromMvc(CapturedOutput output) throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenReturn(token("USER"));

        var result = expectProblem(mockMvc.perform(authenticatedRequest("/api/security/authentication")), 401,
                "unauthorized", "/api/security/authentication", "Unauthorized",
                "A valid Bearer token is required to access this resource.");

        assertNoSecrets(result, output);
    }

    @Test
    @DisplayName("Preserves HTTP 400 for an invalid Bearer authentication request")
    void shouldPreserveBadRequestForInvalidBearerRequest(CapturedOutput output) throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenReturn(token("USER"));

        var result = expectProblem(mockMvc.perform(authenticatedRequest("/api/security/invalid-request")), 400,
                "invalid-authentication-request", "/api/security/invalid-request", "Bad Request",
                "The Bearer authentication request is invalid.")
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("error=\"invalid_request\"")));

        assertNoSecrets(result, output);
    }

    @Test
    @DisplayName("Reports a decoder outage as a sanitized server error")
    void shouldReportDecoderOutageAsSafeServerError(CapturedOutput output) throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenThrow(new JwtException(SENSITIVE_MESSAGE));

        var result = expectProblem(mockMvc.perform(authenticatedRequest("/api/v1/reports/popular-products")), 500,
                "internal-server-error", "/api/v1/reports/popular-products", "Internal Server Error", "An unexpected error occurred.")
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE));

        assertNoSecrets(result, output);
        assertThat(output.getAll()).contains("Authentication service failed");
    }

    private static ResultActions expectProblem(ResultActions result, int code, String type, String path,
                                               String title, String detail) throws Exception {
        return result.andExpect(status().is(code))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(code))
                .andExpect(jsonPath("$.type").value("https://cosmo-cats.market/errors/" + type))
                .andExpect(jsonPath("$.instance").value(CONTEXT_PATH + path))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    private static void assertNoSecrets(ResultActions result, CapturedOutput output) throws Exception {
        var response = result.andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain(TOKEN, CLIENT_SECRET, QUERY_SECRET);
        for (String name : response.getHeaderNames()) {
            for (String value : response.getHeaders(name)) {
                assertThat(value).doesNotContain(TOKEN, CLIENT_SECRET, QUERY_SECRET);
            }
        }
        assertThat(output.getAll()).doesNotContain(TOKEN, CLIENT_SECRET, QUERY_SECRET);
    }

    private static MockHttpServletRequestBuilder apiRequest(String path) {
        return get(CONTEXT_PATH + path).contextPath(CONTEXT_PATH);
    }

    private static MockHttpServletRequestBuilder authenticatedRequest(String path) {
        return apiRequest(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN);
    }

    private static Jwt token(String role) {
        return Jwt.withTokenValue(TOKEN).header("alg", "RS256").subject("test-cat")
                .claim("roles", List.of(role)).claim("client_secret", CLIENT_SECRET).build();
    }

    @RestController
    static class ProbeController {

        @GetMapping("/api/security/denied")
        String denied() {
            throw new AccessDeniedException(SENSITIVE_MESSAGE);
        }

        @GetMapping("/api/security/authentication")
        String authentication() {
            throw new InsufficientAuthenticationException(SENSITIVE_MESSAGE);
        }

        @GetMapping("/api/security/invalid-request")
        String invalidRequest() {
            throw new OAuth2AuthenticationException(BearerTokenErrors.invalidRequest(SENSITIVE_MESSAGE));
        }
    }
}
