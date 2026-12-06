package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;

import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

@ActiveProfiles("test")
@WebMvcTest(ApiSecurityConfigurationTest.ProbeController.class)
@Import({ApiSecurityConfiguration.class, ApiSecurityConfigurationTest.ProbeController.class, ApiProblemFactory.class})
class ApiSecurityConfigurationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    @DisplayName("Rejects an API request without authentication")
    void shouldRejectApiRequestWithoutBearerToken() throws Exception {
        mockMvc.perform(get("/marketplace/api/security-probe").contextPath("/marketplace"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        "Bearer resource_metadata=\"http://localhost/marketplace/.well-known/oauth-protected-resource\""))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());

        verifyNoInteractions(jwtDecoder);
    }

    @Test
    @DisplayName("Authenticates an API request through the JWT decoder")
    void shouldAuthenticateApiRequestUsingJwtDecoder() throws Exception {
        Jwt token = Jwt.withTokenValue("valid-token")
                .header("alg", "RS256")
                .subject("test-cat")
                .build();
        when(jwtDecoder.decode("valid-token")).thenReturn(token);

        mockMvc.perform(get("/marketplace/api/security-probe").contextPath("/marketplace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(content().string("secured"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());

        verify(jwtDecoder).decode("valid-token");
    }

    @Test
    @DisplayName("Rejects a JWT rejected by the decoder")
    void shouldRejectTokenRejectedByDecoder() throws Exception {
        when(jwtDecoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid test token"));

        mockMvc.perform(get("/marketplace/api/security-probe").contextPath("/marketplace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Uses GitHub authentication stored in the server session")
    void shouldUseGithubAuthenticationStoredInSession() throws Exception {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        var githubUser = new DefaultOAuth2User(authorities, Map.of("id", "test-github-cat"), "id");
        var authentication = new OAuth2AuthenticationToken(githubUser, authorities, "github");
        var browserContext = new SecurityContextImpl(authentication);
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY, browserContext);

        mockMvc.perform(get("/marketplace/api/security-probe").contextPath("/marketplace").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("secured"))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));

        assertThat(session.getAttribute(SPRING_SECURITY_CONTEXT_KEY)).isSameAs(browserContext);
        verifyNoInteractions(jwtDecoder);
    }

    @Test
    @DisplayName("Rejects routes outside the API even for an authenticated user")
    void shouldDenyRoutesOutsideApiEvenForAuthenticatedUser() throws Exception {
        mockMvc.perform(get("/marketplace/security-probe").contextPath("/marketplace").with(jwt()))
                .andExpect(status().isForbidden());
    }

    @RestController
    static class ProbeController {

        @GetMapping({"/api/security-probe", "/security-probe"})
        String probe() {
            return "secured";
        }
    }
}
