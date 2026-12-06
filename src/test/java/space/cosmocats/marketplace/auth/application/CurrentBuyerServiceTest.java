package space.cosmocats.marketplace.auth.application;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import org.mockito.Mock;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity;
import space.cosmocats.marketplace.auth.domain.repository.BuyerIdentityRepository;

import static org.mockito.Mockito.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class CurrentBuyerServiceTest {

    @Mock
    private BuyerIdentityRepository buyerIdentityRepository;

    @InjectMocks
    private CurrentBuyerService currentBuyerService;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Resolves the same buyer after GitHub login and email changes")
    void shouldResolveSameBuyerAfterGithubProfileChanges() {
        BuyerIdentity identity = new BuyerIdentity(BuyerIdentity.Provider.GITHUB, "https://github.com", "101");
        UUID buyerId = UUID.randomUUID();
        when(buyerIdentityRepository.getOrCreateBuyerId(identity)).thenReturn(buyerId);

        authenticate(github(101, "old-name", "github"));
        UUID initialBuyerId = currentBuyerService.requireBuyerId();
        authenticate(github(101L, "new-name", "github"));
        UUID buyerIdAfterProfileChange = currentBuyerService.requireBuyerId();

        assertThat(initialBuyerId).isEqualTo(buyerId);
        assertThat(buyerIdAfterProfileChange).isEqualTo(buyerId);
        verify(buyerIdentityRepository, times(2)).getOrCreateBuyerId(identity);
    }

    @Test
    @DisplayName("Resolves a JWT buyer by issuer and subject instead of the buyerId claim")
    void shouldResolveBuyerByIssuerAndSubject() {
        BuyerIdentity identity = new BuyerIdentity(BuyerIdentity.Provider.JWT, "https://issuer.example", "101");
        UUID buyerId = UUID.randomUUID();
        when(buyerIdentityRepository.getOrCreateBuyerId(identity)).thenReturn(buyerId);
        authenticate(jwt("https://issuer.example", "101"));

        UUID actualBuyerId = currentBuyerService.requireBuyerId();

        assertThat(actualBuyerId).isEqualTo(buyerId);
        verify(buyerIdentityRepository).getOrCreateBuyerId(identity);
    }

    @Test
    @DisplayName("Rejects missing, anonymous, and unauthenticated buyer identities")
    void shouldRejectMissingOrAnonymousAuthentication() {
        assertThat(currentBuyerService.isCurrentBuyer(UUID.randomUUID())).isFalse();
        assertThatThrownBy(currentBuyerService::requireBuyerId).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
        authenticate(new AnonymousAuthenticationToken("key", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertThatThrownBy(currentBuyerService::requireBuyerId).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
        authenticate(UsernamePasswordAuthenticationToken.unauthenticated("user", "password"));
        assertThatThrownBy(currentBuyerService::requireBuyerId).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
        verifyNoInteractions(buyerIdentityRepository);
    }

    @ParameterizedTest(name = "authentication={0}")
    @MethodSource("unsupportedIdentities")
    @DisplayName("Rejects unsupported or incomplete buyer identities")
    void shouldRejectUnsupportedOrIncompleteIdentity(Authentication authentication) {
        authenticate(authentication);
        assertThat(currentBuyerService.isCurrentBuyer(UUID.randomUUID())).isFalse();
        assertThatThrownBy(currentBuyerService::requireBuyerId).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(buyerIdentityRepository);
    }

    @Test
    @DisplayName("Matches only the buyer ID stored for the authenticated identity")
    void shouldMatchOnlyStoredBuyerId() {
        UUID buyerId = UUID.randomUUID();
        authenticate(jwt("https://issuer.example", "101"));
        when(buyerIdentityRepository.getOrCreateBuyerId(any())).thenReturn(buyerId);

        assertThat(currentBuyerService.isCurrentBuyer(buyerId)).isTrue();
        assertThat(currentBuyerService.isCurrentBuyer(UUID.randomUUID())).isFalse();
        assertThat(currentBuyerService.isCurrentBuyer(null)).isFalse();
    }

    static Stream<Authentication> unsupportedIdentities() {
        return Stream.of(
                github(101L, "name", "other"), github("101", "name", "github"),
                github(-1L, "name", "github"), github(0, "name", "github"),
                github(1.5, "name", "github"), github(null, "name", "github"),
                jwt(null, "subject"), jwt(" ", "subject"), jwt("https://issuer.example", null),
                jwt("https://issuer.example", " "),
                UsernamePasswordAuthenticationToken.authenticated("user", "", List.of()));
    }

    private static OAuth2AuthenticationToken github(Object id, String login, String registration) {
        var attributes = new java.util.HashMap<String, Object>();
        attributes.put("login", login);
        attributes.put("email", login + "@example.com");
        if (id != null) {
            attributes.put("id", id);
        }
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(authorities, attributes, "login"),
                authorities, registration);
    }

    private static JwtAuthenticationToken jwt(String issuer, String subject) {
        var builder = Jwt.withTokenValue("test-token").header("alg", "RS256")
                .claim("buyerId", UUID.randomUUID().toString()).claim("email", "same@example.com");
        if (issuer != null) {
            builder.claim("iss", issuer);
        }
        if (subject != null) {
            builder.subject(subject);
        }
        return new JwtAuthenticationToken(builder.build(), List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private static void authenticate(Authentication authentication) {
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
