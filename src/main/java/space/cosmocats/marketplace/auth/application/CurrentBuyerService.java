package space.cosmocats.marketplace.auth.application;

import java.util.UUID;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity;
import org.springframework.security.core.context.SecurityContextHolder;
import space.cosmocats.marketplace.auth.domain.repository.BuyerIdentityRepository;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

@Service
@Profile("!no-auth")
@RequiredArgsConstructor
public class CurrentBuyerService {

    private static final String GITHUB_ISSUER = "https://github.com";

    private final BuyerIdentityRepository identities;


    public UUID requireBuyerId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!new AuthenticationTrustResolverImpl().isAuthenticated(authentication)) {
            throw new AuthenticationCredentialsNotFoundException("Authentication is required");
        }
        return identities.getOrCreateBuyerId(identityOf(authentication)
                .orElseThrow(() -> new AccessDeniedException("A supported buyer identity is required")));
    }

    public boolean isCurrentBuyer(UUID buyerId) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!new AuthenticationTrustResolverImpl().isAuthenticated(authentication)) {
            return false;
        }
        return identityOf(authentication)
                .map(identity -> identities.getOrCreateBuyerId(identity).equals(buyerId))
                .orElse(false);
    }

    private Optional<BuyerIdentity> identityOf(Authentication authentication) {

        if (authentication instanceof JwtAuthenticationToken jwt) {
            String issuer = jwt.getToken().getClaimAsString("iss");
            String subject = jwt.getToken().getSubject();
            if (issuer != null && !issuer.isBlank() && subject != null && !subject.isBlank()) {
                return Optional.of(new BuyerIdentity(BuyerIdentity.Provider.JWT, issuer, subject));
            }
        }

        if (authentication instanceof OAuth2AuthenticationToken oauth
                && "github".equals(oauth.getAuthorizedClientRegistrationId())) {
            Object id = oauth.getPrincipal().getAttribute("id");
            if ((id instanceof Long || id instanceof Integer) && ((Number) id).longValue() > 0) {
                return Optional.of(new BuyerIdentity(BuyerIdentity.Provider.GITHUB, GITHUB_ISSUER, id.toString()));
            }
        }

        return Optional.empty();
    }

}
