package space.cosmocats.marketplace.common.config.security;

import java.util.Date;
import java.util.List;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.github.tomakehurst.wiremock.WireMockServer;

import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;

import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

@ActiveProfiles("test")
@WebMvcTest(value = JwtValidationTest.ProbeController.class, properties = {
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://issuer.example",
        "spring.security.oauth2.resourceserver.jwt.audiences=marketplace-test"
})
@Import({ApiSecurityConfiguration.class, JwtValidationTest.ProbeController.class, ApiProblemFactory.class})
class JwtValidationTest {

    private static final String ISSUER = "https://issuer.example";
    private static final String AUDIENCE = "marketplace-test";
    private static final String KEY_ID = "test-signing-key";
    private static final String CONTEXT_PATH = "/marketplace";
    private static final String PROBE_PATH = CONTEXT_PATH + "/api/jwt-probe";
    private static final RSAKey SIGNING_KEY = generateKey();
    private static final RSAKey UNTRUSTED_KEY = generateKey();
    private static final WireMockServer JWKS_SERVER = startJwksServer();

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void jwksProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> JWKS_SERVER.baseUrl() + "/.well-known/jwks.json");
    }

    @AfterAll
    static void stopJwksServer() {
        JWKS_SERVER.stop();
    }

    @ParameterizedTest(name = "hasNotBefore={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("Accepts a valid JWT with or without the optional not-before claim")
    void shouldAcceptValidTokenWithOptionalNotBefore(boolean hasNotBefore) throws Exception {
        var claims = validClaims();
        if (hasNotBefore) {
            claims.notBeforeTime(Date.from(Instant.now().minusSeconds(300)));
        }

        mockMvc.perform(apiRequest(sign(claims.build(), SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isOk())
                .andExpect(content().string("test-cat"));
    }

    @Test
    @DisplayName("Accepts the expected audience among multiple JWT audiences")
    void shouldAcceptExpectedAudienceAmongSeveralAudiences() throws Exception {
        var claims = validClaims().audience(List.of("another-api", AUDIENCE)).build();

        mockMvc.perform(apiRequest(sign(claims, SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isOk())
                .andExpect(content().string("test-cat"));
    }

    @ParameterizedTest(name = "role={0}")
    @ValueSource(strings = {"USER", "ADMIN"})
    @DisplayName("Converts a JWT application role to a Spring authority")
    void shouldConvertJwtRoleToSpringAuthority(String role) throws Exception {
        var claims = validClaims().claim("roles", List.of(role)).build();

        mockMvc.perform(authoritiesRequest(sign(claims, SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItem("ROLE_" + role)));
    }

    @Test
    @DisplayName("Maps application roles without granting authorities from scopes")
    void shouldMapOnlyRolesWhenScopesAreAlsoPresent() throws Exception {
        var claims = validClaims().claim("roles", List.of("USER", "ADMIN"))
                .claim("scope", "catalog.read orders.read").build();

        mockMvc.perform(authoritiesRequest(sign(claims, SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItems("ROLE_USER", "ROLE_ADMIN")))
                .andExpect(jsonPath("$", not(hasItem(startsWith("SCOPE_")))))
                .andExpect(jsonPath("$", not(hasItem("ROLE_catalog.read"))))
                .andExpect(jsonPath("$", not(hasItem("ROLE_orders.read"))));
    }

    @ParameterizedTest(name = "hasEmptyRoleClaim={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("Does not grant application roles from scopes when the roles claim is absent or empty")
    void shouldNotMapScopesWhenRoleClaimIsMissingOrEmpty(boolean hasEmptyRoleClaim) throws Exception {
        var claims = validClaims().claim("scope", "catalog.read");
        if (hasEmptyRoleClaim) {
            claims.claim("roles", List.of());
        }

        mockMvc.perform(authoritiesRequest(sign(claims.build(), SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", not(hasItem(startsWith("SCOPE_")))))
                .andExpect(jsonPath("$", not(hasItem(startsWith("ROLE_")))));
    }

    @Test
    @DisplayName("Does not treat the ADMIN scope as an application authority")
    void shouldNotMapAdminScopeToAuthorities() throws Exception {
        var claims = validClaims().claim("scope", "ADMIN").build();

        mockMvc.perform(authoritiesRequest(sign(claims, SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", not(hasItem("SCOPE_ADMIN"))))
                .andExpect(jsonPath("$", not(hasItem("ROLE_ADMIN"))));
    }

    @ParameterizedTest(name = "role={0}")
    @ValueSource(strings = {"admin", "ROLE_ADMIN"})
    @DisplayName("Does not normalize other role values to ADMIN")
    void shouldNotNormalizeOtherRoleValuesToAdmin(String role) throws Exception {
        var claims = validClaims().claim("roles", List.of(role)).build();

        mockMvc.perform(authoritiesRequest(sign(claims, SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasItem("ROLE_" + role)))
                .andExpect(jsonPath("$", not(hasItem("ROLE_ADMIN"))));
    }

    @ParameterizedTest(name = "role={0}")
    @ValueSource(strings = {"USER", "ADMIN"})
    @DisplayName("Applies the admin policy to cryptographically verified JWTs")
    void shouldApplyAdminPolicyToSignedTokens(String role) throws Exception {
        var claims = validClaims().claim("roles", List.of(role)).build();
        var result = mockMvc.perform(adminRequest(sign(claims, SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));

        if ("ADMIN".equals(role)) {
            result.andExpect(status().isOk())
                    .andExpect(content().string("test-cat"));
        } else {
            result.andExpect(status().isForbidden())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                            containsString("error=\"insufficient_scope\"")));
        }
    }

    @Test
    @DisplayName("Rejects a signed JWT without the required admin role")
    void shouldRejectSignedTokenWithoutAdminRole() throws Exception {
        mockMvc.perform(adminRequest(sign(validClaims().build(), SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @Test
    @DisplayName("Rejects an ADMIN scope without the admin role")
    void shouldRejectSignedTokenWithAdminScopeButNoAdminRole() throws Exception {
        var claims = validClaims().claim("scope", "ADMIN").build();

        mockMvc.perform(adminRequest(sign(claims, SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256)))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    @ParameterizedTest(name = "invalidClaim={0}")
    @EnumSource(InvalidClaim.class)
    @DisplayName("Rejects JWTs with invalid registered claims")
    void shouldRejectInvalidClaims(InvalidClaim invalidClaim) throws Exception {
        var claims = validClaims();
        switch (invalidClaim) {
            case EXPIRED -> claims.expirationTime(Date.from(Instant.now().minusSeconds(300)));
            case NOT_YET_VALID -> claims.notBeforeTime(Date.from(Instant.now().plusSeconds(300)));
            case WRONG_ISSUER -> claims.issuer("https://untrusted.example");
            case MISSING_ISSUER -> claims.claim("iss", null);
            case WRONG_AUDIENCE -> claims.audience("another-api");
            case MISSING_AUDIENCE -> claims.claim("aud", null);
        }

        expectUnauthorized(sign(claims.build(), SIGNING_KEY, KEY_ID, JWSAlgorithm.RS256));
    }

    @Test
    @DisplayName("Rejects an untrusted signing key even when its key ID is known")
    void shouldRejectSignatureFromUntrustedKeyEvenWithKnownKeyId() throws Exception {
        expectUnauthorized(sign(validClaims().build(), UNTRUSTED_KEY, KEY_ID, JWSAlgorithm.RS256));
    }

    @Test
    @DisplayName("Rejects a JWT with an unknown signing key ID")
    void shouldRejectUnknownKeyId() throws Exception {
        expectUnauthorized(sign(validClaims().build(), SIGNING_KEY, "unknown-key", JWSAlgorithm.RS256));
    }

    @Test
    @DisplayName("Rejects RS512 even when the signing key is trusted")
    void shouldRejectRs512EvenWithTrustedKey() throws Exception {
        expectUnauthorized(sign(validClaims().build(), SIGNING_KEY, KEY_ID, JWSAlgorithm.RS512));
    }

    @Test
    @DisplayName("Rejects an HMAC signature using the public key as a shared secret")
    void shouldRejectHmacUsingPublicKeyAsSecret() throws Exception {
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(KEY_ID).build(),
                validClaims().build());
        token.sign(new MACSigner(SIGNING_KEY.toRSAPublicKey().getEncoded()));

        expectUnauthorized(token.serialize());
    }

    @Test
    @DisplayName("Rejects an unsigned JWT")
    void shouldRejectUnsignedToken() throws Exception {
        expectUnauthorized(new PlainJWT(validClaims().build()).serialize());
    }

    @Test
    @DisplayName("Rejects a malformed JWT")
    void shouldRejectMalformedToken() throws Exception {
        expectUnauthorized("not-a-jwt");
    }

    private void expectUnauthorized(String token) throws Exception {
        mockMvc.perform(apiRequest(token))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("error=\"invalid_token\"")))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    private static MockHttpServletRequestBuilder apiRequest(String token) {
        return MockMvcRequestBuilders.get(PROBE_PATH)
                .contextPath(CONTEXT_PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder authoritiesRequest(String token) {
        return MockMvcRequestBuilders.get(CONTEXT_PATH + "/api/jwt-authorities")
                .contextPath(CONTEXT_PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder adminRequest(String token) {
        return MockMvcRequestBuilders.get(CONTEXT_PATH + "/api/v1/reports/popular-products")
                .contextPath(CONTEXT_PATH)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static JWTClaimsSet.Builder validClaims() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject("test-cat")
                .issueTime(Date.from(now.minusSeconds(600)))
                .expirationTime(Date.from(now.plusSeconds(900)));
    }

    private static String sign(JWTClaimsSet claims, RSAKey key, String keyId, JWSAlgorithm algorithm) throws JOSEException {
        var token = new SignedJWT(new JWSHeader.Builder(algorithm).keyID(keyId).build(), claims);
        token.sign(new RSASSASigner(key));
        return token.serialize();
    }

    private static RSAKey generateKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(KEY_ID).generate();
        } catch (JOSEException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static WireMockServer startJwksServer() {
        var server = new WireMockServer(wireMockConfig().dynamicPort().bindAddress("127.0.0.1"));
        server.stubFor(get(urlEqualTo("/.well-known/jwks.json"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(new JWKSet(SIGNING_KEY.toPublicJWK()).toString())));
        server.start();
        return server;
    }

    enum InvalidClaim {
        EXPIRED, NOT_YET_VALID, WRONG_ISSUER, MISSING_ISSUER, WRONG_AUDIENCE, MISSING_AUDIENCE
    }

    @RestController
    static class ProbeController {

        @GetMapping({"/api/jwt-probe", "/api/v1/reports/popular-products"})
        String probe(@AuthenticationPrincipal Jwt jwt) {
            return jwt.getSubject();
        }

        @GetMapping("/api/jwt-authorities")
        List<String> authorities(Authentication authentication) {
            return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList();
        }
    }
}
