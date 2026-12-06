package space.cosmocats.marketplace.common.config.security;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.HttpHeaders;
import org.springframework.web.util.UriUtils;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.AuthenticationException;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;

import space.cosmocats.marketplace.auth.web.controller.ProfileController;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.security.web.WebAttributes.AUTHENTICATION_EXCEPTION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

@ActiveProfiles({"test", "github"})
@WebMvcTest(controllers = ProfileController.class,
        properties = {"GITHUB_CLIENT_ID=test-client", "GITHUB_CLIENT_SECRET=test-secret"})
@Import({ApiSecurityConfiguration.class, BrowserSecurityConfiguration.class, ApiProblemFactory.class})
@ExtendWith(OutputCaptureExtension.class)
@Isolated("Captures output to verify that OAuth failures do not disclose credentials")
class GithubLoginFailureTest {

    private static final String CONTEXT_PATH = "/marketplace";
    private static final String CALLBACK = CONTEXT_PATH + "/login/oauth2/code/github";
    private static final String CLIENT_SECRET = "canary-github-client-secret";
    private static final String ACCESS_TOKEN = "canary-github-access-token";
    private static final String AUTHORIZATION_CODE = "canary-github-authorization-code";
    private static final String FAILURE_MESSAGE = "Unable to sign in with GitHub. Please try again.";
    private static final String CANCELLATION_MESSAGE = "GitHub sign-in was cancelled. You can try again.";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenResponseClient;

    @ParameterizedTest(name = "errorCode={0}")
    @ValueSource(strings = {"access_denied", "server_error", "untrusted_error"})
    @DisplayName("Sanitizes a GitHub provider error and allows another login attempt")
    void shouldSanitizeProviderErrorAndAllowRetry(String errorCode, CapturedOutput output) throws Exception {
        var authorization = startAuthorization();
        var session = (MockHttpSession) authorization.getRequest().getSession(false);
        String providerError = ("untrusted_error".equals(errorCode)) ? CLIENT_SECRET : errorCode;

        var failure = mockMvc.perform(get(CALLBACK).contextPath(CONTEXT_PATH).session(session)
                        .param("state", state(authorization)).param("error", providerError)
                        .param("error_description", CLIENT_SECRET + " " + ACCESS_TOKEN)
                        .param("error_uri", "https://example.invalid/" + AUTHORIZATION_CODE))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONTEXT_PATH + "/login?error"))
                .andReturn();

        String message = ("access_denied".equals(errorCode)) ? CANCELLATION_MESSAGE : FAILURE_MESSAGE;
        assertSafeFailure(failure, message, output);
        verifyNoInteractions(tokenResponseClient);
        mockMvc.perform(get(CONTEXT_PATH + "/oauth2/authorization/github").contextPath(CONTEXT_PATH).session(session))
                .andExpect(status().isFound());
    }

    @Test
    @DisplayName("Sanitizes token exchange failures and their causes")
    void shouldSanitizeTokenExchangeFailureAndItsCause(CapturedOutput output) throws Exception {
        when(tokenResponseClient.getTokenResponse(any())).thenThrow(new OAuth2AuthorizationException(
                new OAuth2Error("invalid_client", CLIENT_SECRET, "https://example.invalid/" + ACCESS_TOKEN),
                new IllegalStateException(ACCESS_TOKEN)));
        var authorization = startAuthorization();

        var failure = mockMvc.perform(get(CALLBACK).contextPath(CONTEXT_PATH)
                        .session((MockHttpSession) authorization.getRequest().getSession(false))
                        .param("state", state(authorization)).param("code", AUTHORIZATION_CODE))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONTEXT_PATH + "/login?error"))
                .andReturn();

        assertSafeFailure(failure, FAILURE_MESSAGE, output);
        verify(tokenResponseClient).getTokenResponse(any());
    }

    @Test
    @DisplayName("Sanitizes a callback without a saved authorization request")
    void shouldSanitizeCallbackWithoutAuthorizationRequest(CapturedOutput output) throws Exception {
        var failure = mockMvc.perform(get(CALLBACK).contextPath(CONTEXT_PATH)
                        .param("code", AUTHORIZATION_CODE).param("state", CLIENT_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONTEXT_PATH + "/login?error"))
                .andReturn();

        assertSafeFailure(failure, FAILURE_MESSAGE, output);
        verifyNoInteractions(tokenResponseClient);
    }

    @Test
    @DisplayName("Rejects a mismatched OAuth state without exposing callback data")
    void shouldRejectMismatchedStateWithoutExposingCallbackData(CapturedOutput output) throws Exception {
        var authorization = startAuthorization();
        var failure = mockMvc.perform(get(CALLBACK).contextPath(CONTEXT_PATH)
                        .session((MockHttpSession) authorization.getRequest().getSession(false))
                        .param("code", AUTHORIZATION_CODE).param("state", CLIENT_SECRET))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(CONTEXT_PATH + "/login?error"))
                .andReturn();

        assertSafeFailure(failure, FAILURE_MESSAGE, output);
        verifyNoInteractions(tokenResponseClient);
    }

    private MvcResult startAuthorization() throws Exception {
        return mockMvc.perform(get(CONTEXT_PATH + "/oauth2/authorization/github").contextPath(CONTEXT_PATH))
                .andExpect(status().isFound())
                .andReturn();
    }

    private static String state(MvcResult authorization) {
        String state = UriComponentsBuilder.fromUriString(authorization.getResponse().getHeader(HttpHeaders.LOCATION))
                .build().getQueryParams().getFirst("state");
        assertThat(state).isNotBlank();
        return UriUtils.decode(state, StandardCharsets.UTF_8);
    }

    private void assertSafeFailure(MvcResult failure, String message, CapturedOutput output) throws Exception {
        var session = (MockHttpSession) failure.getRequest().getSession(false);
        assertThat(session).isNotNull();
        assertThat(session.getAttribute(SPRING_SECURITY_CONTEXT_KEY)).isNull();
        var savedException = (AuthenticationException) session.getAttribute(AUTHENTICATION_EXCEPTION);
        assertThat(savedException).hasMessage(message).hasNoCause();
        var attributes = session.getAttributeNames();
        while (attributes.hasMoreElements()) {
            assertNoSecrets(String.valueOf(session.getAttribute(attributes.nextElement())));
        }
        assertNoSecrets(failure.getResponse().getContentAsString());
        for (String name : failure.getResponse().getHeaderNames()) {
            failure.getResponse().getHeaders(name).forEach(GithubLoginFailureTest::assertNoSecrets);
        }

        var page = mockMvc.perform(get(CONTEXT_PATH + "/login?error").contextPath(CONTEXT_PATH).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Invalid credentials")))
                .andReturn();
        assertNoSecrets(page.getResponse().getContentAsString());
        assertNoSecrets(output.getAll());
    }

    private static void assertNoSecrets(String value) {
        assertThat(value).doesNotContain(CLIENT_SECRET, ACCESS_TOKEN, AUTHORIZATION_CODE);
    }
}
