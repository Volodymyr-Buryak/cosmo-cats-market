package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.Set;
import java.util.List;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.HttpHeaders;
import org.springframework.web.util.UriUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2UserAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;

import tools.jackson.databind.ObjectMapper;

import space.cosmocats.marketplace.auth.web.dto.CsrfResponse;
import space.cosmocats.marketplace.auth.web.controller.CsrfController;
import space.cosmocats.marketplace.auth.web.controller.ProfileController;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

@ActiveProfiles({"test", "github"})
@WebMvcTest(controllers = {ProfileController.class, CsrfController.class, GithubRoleLoginTest.ProbeController.class},
        properties = {"GITHUB_CLIENT_ID=test-client", "GITHUB_CLIENT_SECRET=test-secret"})
@Import({ApiSecurityConfiguration.class, BrowserSecurityConfiguration.class, ApiProblemFactory.class,
        MethodSecurityConfiguration.class, GithubRoleLoginTest.ProbeController.class,
        GithubRoleLoginTest.RoleProbeService.class})
class GithubRoleLoginTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenResponseClient;

    @MockitoBean
    private OAuth2UserService<OAuth2UserRequest, OAuth2User> userService;

    @ParameterizedTest(name = "githubId={0}")
    @ValueSource(longs = {101L, 202L})
    @DisplayName("Persists the USER role after the GitHub callback and rejects administrative access")
    void shouldPersistMappedRolesFromActualOAuthCallbackAndEnforceThemInApi(long githubId) throws Exception {
        when(tokenResponseClient.getTokenResponse(any())).thenReturn(OAuth2AccessTokenResponse.withToken("test-github-token")
                .tokenType(OAuth2AccessToken.TokenType.BEARER).expiresIn(300).scopes(Set.of("read:user")).build());
        Map<String, Object> attributes = Map.of("id", githubId, "login", "101", "email", "101", "roles", List.of("ADMIN"));
        var user = new DefaultOAuth2User(List.of(new OAuth2UserAuthority(attributes),
                new SimpleGrantedAuthority("SCOPE_read:user")), attributes, "id");
        when(userService.loadUser(any())).thenReturn(user);

        var authorization = mockMvc.perform(get("/marketplace/oauth2/authorization/github").contextPath("/marketplace"))
                .andExpect(status().isFound())
                .andReturn();
        String state = UriComponentsBuilder.fromUriString(authorization.getResponse().getHeader(HttpHeaders.LOCATION))
                .build().getQueryParams().getFirst("state");
        assertThat(state).isNotBlank();
        var callback = mockMvc.perform(get("/marketplace/login/oauth2/code/github").contextPath("/marketplace")
                        .session((MockHttpSession) authorization.getRequest().getSession(false))
                        .param("state", UriUtils.decode(state, StandardCharsets.UTF_8)).param("code", "test-code"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/marketplace/profile"))
                .andReturn();

        var session = (MockHttpSession) callback.getRequest().getSession(false);
        assertThat(session).isNotNull();
        var context = (SecurityContext) session.getAttribute(SPRING_SECURITY_CONTEXT_KEY);
        var authorities = context.getAuthentication().getAuthorities();
        assertThat(authorities).extracting(GrantedAuthority::getAuthority).contains("ROLE_USER", "SCOPE_read:user");
        assertThat(authorities).extracting(GrantedAuthority::getAuthority).doesNotContain("ROLE_ADMIN");

        mockMvc.perform(get("/marketplace/api/role-probe/user").contextPath("/marketplace").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string("user-allowed"));
        mockMvc.perform(get("/marketplace/api/role-probe/admin").contextPath("/marketplace").session(session))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/marketplace/profile").contextPath("/marketplace").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(Long.toString(githubId)));
        mockMvc.perform(get("/marketplace/api/v1/reports/popular-products").contextPath("/marketplace").session(session))
                .andExpect(status().isForbidden());
        var csrfResult = mockMvc.perform(get("/marketplace/csrf").contextPath("/marketplace").session(session))
                .andExpect(status().isOk())
                .andReturn();
        var csrf = objectMapper.readValue(csrfResult.getResponse().getContentAsString(), CsrfResponse.class);
        mockMvc.perform(post("/marketplace/api/v1/products").contextPath("/marketplace").session(session)
                        .header(csrf.headerName(), csrf.token()))
                .andExpect(status().isForbidden());

        when(jwtDecoder.decode("admin-jwt")).thenReturn(Jwt.withTokenValue("admin-jwt").header("alg", "RS256")
                .subject("jwt-admin").claim("roles", List.of("ADMIN")).build());
        mockMvc.perform(get("/marketplace/api/v1/reports/popular-products").contextPath("/marketplace").session(session)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer admin-jwt"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/marketplace/api/v1/reports/popular-products").contextPath("/marketplace").session(session))
                .andExpect(status().isForbidden());

        verify(tokenResponseClient).getTokenResponse(any());
        verify(userService).loadUser(any());
    }

    @ParameterizedTest(name = "role={0}")
    @ValueSource(strings = {"USER", "ADMIN"})
    @DisplayName("Applies the same service role rules to JWT authentication")
    void shouldApplySameServiceRoleRulesToJwt(String role) throws Exception {
        when(jwtDecoder.decode("role-jwt")).thenReturn(Jwt.withTokenValue("role-jwt").header("alg", "RS256")
                .subject("jwt-cat").claim("roles", List.of(role)).build());

        mockMvc.perform(get("/marketplace/api/role-probe/user").contextPath("/marketplace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer role-jwt"))
                .andExpect(status().isOk())
                .andExpect(content().string("user-allowed"));
        int adminStatus = (role.equals("ADMIN")) ? 200 : 403;
        mockMvc.perform(get("/marketplace/api/role-probe/admin").contextPath("/marketplace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer role-jwt"))
                .andExpect(status().is(adminStatus));
    }

    @ParameterizedTest(name = "source={0}")
    @ValueSource(strings = {"scope", "prefixed-role"})
    @DisplayName("Rejects scopes and double-prefixed values as application roles")
    void shouldNotTreatScopeOrDoublePrefixedRoleAsApplicationRole(String source) throws Exception {
        var token = Jwt.withTokenValue("wrong-role-jwt").header("alg", "RS256").subject("jwt-cat");
        if (source.equals("scope")) {
            token.claim("scope", "ADMIN");
        } else {
            token.claim("roles", List.of("ROLE_ADMIN"));
        }
        when(jwtDecoder.decode("wrong-role-jwt")).thenReturn(token.build());
        for (String role : List.of("user", "admin")) {
            mockMvc.perform(get("/marketplace/api/role-probe/" + role).contextPath("/marketplace")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer wrong-role-jwt"))
                    .andExpect(status().isForbidden());
        }
    }

    @RestController
    static class ProbeController {

        private final RoleProbeService roleProbeService;

        ProbeController(RoleProbeService roleProbeService) {
            this.roleProbeService = roleProbeService;
        }

        @RequestMapping({"/api/v1/reports/popular-products", "/api/v1/products"})
        String probe() {
            return "allowed";
        }

        @GetMapping("/api/role-probe/user")
        String userRole() {
            return roleProbeService.userOperation();
        }

        @GetMapping("/api/role-probe/admin")
        String adminRole() {
            return roleProbeService.adminOperation();
        }
    }

    static class RoleProbeService {
        @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
        public String userOperation() {
            return "user-allowed";
        }

        @PreAuthorize("hasRole('ADMIN')")
        public String adminOperation() {
            return "admin-allowed";
        }
    }
}
