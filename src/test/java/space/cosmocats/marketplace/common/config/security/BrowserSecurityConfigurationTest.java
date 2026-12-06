package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.List;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import org.springframework.http.HttpHeaders;
import org.springframework.web.util.UriUtils;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;

import space.cosmocats.marketplace.auth.web.controller.ProfileController;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.mockito.Mockito.verifyNoInteractions;

import static org.assertj.core.api.Assertions.assertThat;

import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

@ActiveProfiles({"test", "github"})
@WebMvcTest(controllers = {ApiSecurityConfigurationTest.ProbeController.class, ProfileController.class},
        properties = {"GITHUB_CLIENT_ID=test-client", "GITHUB_CLIENT_SECRET=test-secret"})
@Import({ApiSecurityConfiguration.class, BrowserSecurityConfiguration.class, ApiProblemFactory.class})
class BrowserSecurityConfigurationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    @DisplayName("Serves the generated GitHub login page")
    void shouldProvideGeneratedLoginPage() throws Exception {
        mockMvc.perform(get("/marketplace/login").contextPath("/marketplace"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/marketplace/oauth2/authorization/github")));
    }

    @Test
    @DisplayName("Starts GitHub authorization and stores OAuth state in the session")
    void shouldStartAuthorizationAndStoreStateInSession() throws Exception {
        mockMvc.perform(get("http://localhost:8081/marketplace/oauth2/authorization/github").contextPath("/marketplace"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("https://github.com/login/oauth/authorize")))
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("client_id=test-client")))
                .andExpect(header().string(HttpHeaders.LOCATION,
                        containsString("redirect_uri=http://localhost:8081/marketplace/login/oauth2/code/github")))
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("state=")))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNotNull());
    }

    @Test
    @DisplayName("Processes a failed GitHub callback without authenticating the user")
    void shouldProcessProviderErrorCallbackWithoutAuthentication() throws Exception {
        var authorization = mockMvc.perform(get("/marketplace/oauth2/authorization/github").contextPath("/marketplace"))
                .andExpect(status().isFound())
                .andReturn();
        var session = (MockHttpSession) authorization.getRequest().getSession(false);
        String state = UriComponentsBuilder.fromUriString(authorization.getResponse().getHeader(HttpHeaders.LOCATION))
                .build().getQueryParams().getFirst("state");
        assertThat(state).isNotBlank();

        mockMvc.perform(get("/marketplace/login/oauth2/code/github").contextPath("/marketplace")
                        .session(session).param("state", UriUtils.decode(state, StandardCharsets.UTF_8)).param("error", "access_denied"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/marketplace/login?error"));

        assertThat(session.getAttribute(SPRING_SECURITY_CONTEXT_KEY)).isNull();
        mockMvc.perform(get("/marketplace/login?error").contextPath("/marketplace"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Rejects an OAuth callback without a saved authorization request")
    void shouldRejectCallbackWithoutSavedAuthorizationRequest() throws Exception {
        mockMvc.perform(get("/marketplace/login/oauth2/code/github").contextPath("/marketplace")
                        .param("code", "untrusted-test-code").param("state", "untrusted-state"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/marketplace/login?error"))
                .andExpect(result -> assertThat(result.getRequest().getSession()
                        .getAttribute(SPRING_SECURITY_CONTEXT_KEY)).isNull());
    }

    @Test
    @DisplayName("Retains CSRF protection for browser requests")
    void shouldKeepBrowserCsrfProtection() throws Exception {
        mockMvc.perform(post("/marketplace/logout").contextPath("/marketplace").with(oauth2Login()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Returns a Bearer challenge for unauthenticated API requests")
    void shouldKeepBearerChallengeForApi() throws Exception {
        mockMvc.perform(get("/marketplace/api/v1/reports/popular-products").contextPath("/marketplace"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("Bearer")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());
    }

    @Test
    @DisplayName("Redirects an anonymous profile request to GitHub login")
    void shouldRedirectAnonymousProfileRequestToLogin() throws Exception {
        mockMvc.perform(get("/marketplace/profile").contextPath("/marketplace")
                        .header(HttpHeaders.ACCEPT, "text/html"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/marketplace/oauth2/authorization/github"));
    }

    @Test
    @DisplayName("Returns only public profile fields from the GitHub session")
    void shouldReturnOnlyPublicProfileFieldsFromGithubSession() throws Exception {
        mockMvc.perform(get("/marketplace/profile").contextPath("/marketplace").session(githubSession()))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"id\":\"12345\",\"login\":\"space-cat\"}"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("private@example.test", "canary-profile-secret"));

        verifyNoInteractions(jwtDecoder);
    }

    @Test
    @DisplayName("Recognizes a GitHub session while denying administrative API access")
    void shouldRecognizeGithubSessionButKeepAdminApiForbidden() throws Exception {
        mockMvc.perform(get("/marketplace/api/v1/reports/popular-products").contextPath("/marketplace").session(githubSession()))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    @DisplayName("Does not use a Bearer token to authenticate the browser profile")
    void shouldNotUseBearerTokenToAuthorizeBrowserProfile() throws Exception {
        mockMvc.perform(get("/marketplace/profile").contextPath("/marketplace")
                        .header(HttpHeaders.ACCEPT, "text/html")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer api-only-token"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/marketplace/oauth2/authorization/github"));

        verifyNoInteractions(jwtDecoder);
    }

    private static MockHttpSession githubSession() {
        var authorities = List.of(new SimpleGrantedAuthority("OAUTH2_USER"));
        var user = new DefaultOAuth2User(authorities, Map.of(
                "id", 12345L, "login", "space-cat", "email", "private@example.test",
                "access_token", "canary-profile-secret"), "id");
        var authentication = new OAuth2AuthenticationToken(user, authorities, "github");
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authentication));
        return session;
    }

    @Test
    @DisplayName("Rejects routes outside the configured browser flow")
    void shouldKeepUnconfiguredRoutesDenied() throws Exception {
        mockMvc.perform(get("/marketplace/unconfigured").contextPath("/marketplace").with(oauth2Login()))
                .andExpect(status().isForbidden());
    }
}
