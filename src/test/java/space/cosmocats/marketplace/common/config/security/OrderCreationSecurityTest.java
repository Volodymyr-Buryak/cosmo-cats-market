package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.util.Currency;
import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;

import space.cosmocats.marketplace.order.domain.model.Order;
import space.cosmocats.marketplace.order.web.OrderController;
import space.cosmocats.marketplace.order.web.OrderMapperImpl;
import space.cosmocats.marketplace.product.domain.model.Product;
import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity;
import space.cosmocats.marketplace.product.domain.model.value.Money;
import space.cosmocats.marketplace.order.domain.model.value.OrderItem;
import space.cosmocats.marketplace.auth.web.controller.BuyerController;
import space.cosmocats.marketplace.product.domain.model.value.Quantity;
import space.cosmocats.marketplace.order.domain.repository.OrderRepository;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;
import space.cosmocats.marketplace.product.application.service.ProductService;
import space.cosmocats.marketplace.common.security.CurrentBuyerTestConfiguration;
import space.cosmocats.marketplace.auth.domain.repository.BuyerIdentityRepository;
import space.cosmocats.marketplace.order.application.service.impl.OrderServiceImpl;
import space.cosmocats.marketplace.order.application.service.impl.AuthenticatedOrderQueryService;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

@ActiveProfiles("test")
@WebMvcTest({OrderController.class, BuyerController.class})
@Import({ApiSecurityConfiguration.class, MethodSecurityConfiguration.class, OrderServiceImpl.class,
        AuthenticatedOrderQueryService.class, CurrentBuyerTestConfiguration.class, OrderMapperImpl.class, ApiProblemFactory.class})
class OrderCreationSecurityTest {

    private static final UUID BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000002");
    private static final UUID PRODUCT_ID = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final String CONTEXT_PATH = "/marketplace";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BuyerIdentityRepository buyerIdentityRepository;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private OrderRepository orderRepository;

    @MockitoBean
    private ProductService productService;

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"github", "USER", "ADMIN"})
    @DisplayName("Resolves the authenticated buyer ID and creates an order for that buyer")
    void shouldResolveBuyerIdAndCreateOwnOrder(String authenticationSource) throws Exception {
        when(buyerIdentityRepository.getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
        when(orderRepository.create(any(Order.class))).thenReturn(order());
        when(productService.getProductById(PRODUCT_ID)).thenReturn(Product.builder().id(PRODUCT_ID).name("Blue Star")
                .description("Equipment").categoryId(PRODUCT_ID).stock(new Quantity(10))
                .price(new Money(Currency.getInstance("USD"), BigDecimal.TEN)).build());

        mockMvc.perform(authenticate(get(CONTEXT_PATH + "/api/v1/buyers/me"), authenticationSource))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buyerId").value(BUYER_ID.toString()))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        mockMvc.perform(authenticate(create(BUYER_ID), authenticationSource))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.buyerId").value(BUYER_ID.toString()))
                .andExpect(header().string(HttpHeaders.LOCATION, "http://localhost/marketplace/api/v1/orders/" + PRODUCT_ID));

        verify(productService).getProductById(PRODUCT_ID);
        verify(orderRepository).create(argThat(created -> created.getBuyerId().equals(BUYER_ID)
                && created.getItems().getFirst().productId().equals(PRODUCT_ID)
                && created.getItems().getFirst().quantity().equals(new Quantity(2))));
        BuyerIdentity key = (authenticationSource.equals("github"))
                ? new BuyerIdentity(BuyerIdentity.Provider.GITHUB, "https://github.com", "101")
                : new BuyerIdentity(BuyerIdentity.Provider.JWT, "https://issuer.example", authenticationSource);
        verify(buyerIdentityRepository, times(2)).getOrCreateBuyerId(key);
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"github", "USER", "ADMIN"})
    @DisplayName("Rejects creating an order for another buyer, including ADMIN")
    void shouldRejectCreatingOrderForAnotherBuyer(String authenticationSource) throws Exception {
        when(buyerIdentityRepository.getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
        mockMvc.perform(authenticate(create(OTHER_BUYER_ID), authenticationSource))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
        verifyNoInteractions(orderRepository);
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"", "invalid", "missing-subject", "no-role"})
    @DisplayName("Rejects order creation without valid authentication and an application role")
    void shouldRejectOrderCreationWithoutValidAuthenticationAndRole(String authenticationSource) throws Exception {
        var request = create(BUYER_ID);
        int expected = 401;
        if (authenticationSource.isEmpty()) {
            request.with(csrf());
        } else if (authenticationSource.equals("invalid")) {
            when(jwtDecoder.decode(authenticationSource)).thenThrow(new BadJwtException("Invalid test token"));
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + authenticationSource);
        } else {
            var jwt = Jwt.withTokenValue(authenticationSource).header("alg", "RS256").issuer("https://issuer.example")
                    .claim("email", "same@example.com");
            if (authenticationSource.equals("missing-subject")) {
                jwt.claim("roles", List.of("USER"));
            } else {
                jwt.subject("subject").claim("scope", "ADMIN");
            }
            when(jwtDecoder.decode(authenticationSource)).thenReturn(jwt.build());
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + authenticationSource);
            expected = 403;
        }
        mockMvc.perform(request)
                .andExpect(status().is(expected));
        verifyNoInteractions(orderRepository, buyerIdentityRepository);
    }

    @Test
    @DisplayName("Requires a CSRF token when creating an order through a GitHub session")
    void shouldRequireCsrfForSessionOrderCreation() throws Exception {
        mockMvc.perform(create(BUYER_ID).session(githubSession()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(orderRepository, buyerIdentityRepository);
    }

    @Test
    @DisplayName("Rejects an anonymous request for the current buyer ID")
    void shouldRejectAnonymousBuyerIdentityRequest() throws Exception {
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/buyers/me").contextPath(CONTEXT_PATH))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(buyerIdentityRepository);
    }

    private MockHttpServletRequestBuilder authenticate(MockHttpServletRequestBuilder request, String authenticationSource) {
        request.contextPath(CONTEXT_PATH);
        if (authenticationSource.equals("github")) {
            return request.session(githubSession()).with(csrf());
        }
        when(jwtDecoder.decode(authenticationSource)).thenReturn(Jwt.withTokenValue(authenticationSource).header("alg", "RS256")
                .issuer("https://issuer.example").subject(authenticationSource).claim("roles", List.of(authenticationSource)).build());
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + authenticationSource);
    }

    private static MockHttpSession githubSession() {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        var user = new DefaultOAuth2User(authorities, Map.of("id", 101L, "login", "cat"), "id");
        var session = new MockHttpSession();
        session.setAttribute(SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(new OAuth2AuthenticationToken(user, authorities, "github")));
        return session;
    }

    private static MockHttpServletRequestBuilder create(UUID buyerId) {
        return post(CONTEXT_PATH + "/api/v1/orders").contextPath(CONTEXT_PATH).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"buyerId":"%s","items":[{"productId":"%s","quantity":2}]}
                        """.formatted(buyerId, PRODUCT_ID));
    }

    private static Order order() {
        return Order.builder()
                .id(PRODUCT_ID)
                .buyerId(BUYER_ID)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z"))
                .items(List.of(OrderItem.builder()
                        .productId(PRODUCT_ID)
                        .productName("Equipment")
                        .unitPrice(new Money(Currency.getInstance("USD"), BigDecimal.TEN))
                        .quantity(new Quantity(2))
                        .build()))
                .build();
    }
}
