package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.user.OAuth2UserAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import static org.assertj.core.api.Assertions.assertThat;

class GithubAuthoritiesMapperTest {

    private final GithubAuthoritiesMapper objectMapper = new GithubAuthoritiesMapper();

    @ParameterizedTest(name = "id={0}")
    @ValueSource(longs = {101L, 202L})
    @DisplayName("Grants only USER regardless of the GitHub account ID")
    void shouldAlwaysGrantOnlyUserRegardlessOfGithubId(long id) {
        var mapped = objectMapper.mapAuthorities(List.of(new OAuth2UserAuthority(Map.of("id", id))));
        assertThat(mapped).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_USER", "OAUTH2_USER");
    }

    @Test
    @DisplayName("Preserves OAuth scopes when assigning application authorities")
    void shouldPreserveOAuthScopes() {
        var mapped = objectMapper.mapAuthorities(List.of(new OAuth2UserAuthority(Map.of("id", 101L)),
                new SimpleGrantedAuthority("SCOPE_read:user")));
        assertThat(mapped).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_USER", "OAUTH2_USER", "SCOPE_read:user");
    }

    @Test
    @DisplayName("Ignores provider role claims and incoming application roles")
    void shouldNotTrustProviderClaimsOrIncomingApplicationRoles() {
        var authority = new OAuth2UserAuthority(Map.of("id", 101L, "login", "admin", "email", "admin@example.test",
                "roles", List.of("ADMIN")));
        var mapped = objectMapper.mapAuthorities(List.of(authority, new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("ROLE_SUPERUSER")));
        assertThat(mapped).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_USER", "OAUTH2_USER");
    }

}
