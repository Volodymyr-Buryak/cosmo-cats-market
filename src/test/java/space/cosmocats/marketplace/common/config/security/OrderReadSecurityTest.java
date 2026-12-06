package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
import space.cosmocats.marketplace.product.domain.model.value.Money;
import space.cosmocats.marketplace.order.domain.model.value.OrderItem;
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
import static org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

@ActiveProfiles("test")
@WebMvcTest(OrderController.class)
@Import({ApiSecurityConfiguration.class, MethodSecurityConfiguration.class, CurrentBuyerTestConfiguration.class, OrderServiceImpl.class,
        AuthenticatedOrderQueryService.class, OrderMapperImpl.class, ApiProblemFactory.class})
class OrderReadSecurityTest {

    private static final UUID BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000002");
    private static final UUID ORDER_ID = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_ORDER_ID = UUID.fromString("30000000-0000-4000-8000-000000000002");
    private static final String CONTEXT_PATH = "/marketplace";
    private static final String ORDERS_PATH = CONTEXT_PATH + "/api/v1/orders";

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
    @ValueSource(strings = {"github", "USER"})
    @DisplayName("Lists only the authenticated buyer's orders and ignores the buyerId query parameter")
    void shouldListOrdersOnlyForTrustedBuyer(String authenticationSource) throws Exception {
        when(buyerIdentityRepository.getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
        when(orderRepository.findByBuyerId(BUYER_ID)).thenReturn(List.of(order(ORDER_ID, BUYER_ID)));

        mockMvc.perform(authenticate(get(ORDERS_PATH).param("buyerId", OTHER_BUYER_ID.toString()), authenticationSource))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].buyerId").value(BUYER_ID.toString()));

        verify(orderRepository).findByBuyerId(BUYER_ID);
        verify(orderRepository, never()).findAll();
        verifyNoMoreInteractions(orderRepository);
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"github", "USER"})
    @DisplayName("Returns an empty order list for a buyer without orders")
    void shouldReturnEmptyListForBuyerWithoutOrders(String authenticationSource) throws Exception {
        when(buyerIdentityRepository.getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
        when(orderRepository.findByBuyerId(BUYER_ID)).thenReturn(List.of());

        mockMvc.perform(authenticate(get(ORDERS_PATH), authenticationSource))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        verify(orderRepository).findByBuyerId(BUYER_ID);
        verifyNoMoreInteractions(orderRepository);
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"github", "USER"})
    @DisplayName("Allows GET and HEAD requests for the current buyer's order")
    void shouldAllowGetAndHeadForOwnOrder(String authenticationSource) throws Exception {
        when(buyerIdentityRepository.getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
        when(orderRepository.findByIdAndBuyerId(ORDER_ID, BUYER_ID)).thenReturn(Optional.of(order(ORDER_ID, BUYER_ID)));

        mockMvc.perform(authenticate(get(ORDERS_PATH + "/" + ORDER_ID), authenticationSource))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buyerId").value(BUYER_ID.toString()));
        mockMvc.perform(authenticate(head(ORDERS_PATH + "/" + ORDER_ID), authenticationSource))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buyerId").value(BUYER_ID.toString()));
        verify(orderRepository, times(2)).findByIdAndBuyerId(ORDER_ID, BUYER_ID);
        verify(orderRepository, never()).findById(any());
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"github", "USER"})
    @DisplayName("Returns HTTP 404 for foreign and missing orders through GET and HEAD")
    void shouldReturnNotFoundForForeignAndMissingOrders(String authenticationSource) throws Exception {
        when(buyerIdentityRepository.getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
        when(orderRepository.findByIdAndBuyerId(OTHER_ORDER_ID, BUYER_ID)).thenReturn(Optional.empty());
        when(orderRepository.findByIdAndBuyerId(ORDER_ID, BUYER_ID)).thenReturn(Optional.empty());

        for (UUID id : List.of(OTHER_ORDER_ID, ORDER_ID)) {
            mockMvc.perform(authenticate(get(ORDERS_PATH + "/" + id), authenticationSource))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.buyerId").doesNotExist());
            mockMvc.perform(authenticate(head(ORDERS_PATH + "/" + id), authenticationSource))
                    .andExpect(status().isNotFound());
        }
        verify(orderRepository, never()).findById(any());
        verify(orderRepository, never()).findAll();
    }

    @Test
    @DisplayName("Allows ADMIN to read all orders without registering a buyer identity")
    void shouldAllowAdminToReadAllOrdersWithoutBuyerRegistration() throws Exception {
        when(orderRepository.findAll()).thenReturn(List.of(order(ORDER_ID, BUYER_ID), order(OTHER_ORDER_ID, OTHER_BUYER_ID)));
        when(orderRepository.findById(OTHER_ORDER_ID)).thenReturn(Optional.of(order(OTHER_ORDER_ID, OTHER_BUYER_ID)));

        mockMvc.perform(authenticate(get(ORDERS_PATH), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(authenticate(get(ORDERS_PATH + "/" + OTHER_ORDER_ID), "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buyerId").value(OTHER_BUYER_ID.toString()));
        verify(orderRepository).findAll();
        verify(orderRepository).findById(OTHER_ORDER_ID);
        verifyNoMoreInteractions(orderRepository);
        verifyNoInteractions(buyerIdentityRepository);
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"anonymous", "invalid", "no-role"})
    @DisplayName("Rejects order reads without valid authentication and an application role")
    void shouldRejectOrderReadsWithoutValidAuthenticationAndRole(String authenticationSource) throws Exception {
        var request = get(ORDERS_PATH).contextPath(CONTEXT_PATH);
        int expected = 401;
        if (authenticationSource.equals("invalid")) {
            when(jwtDecoder.decode(authenticationSource)).thenThrow(new BadJwtException("Invalid test token"));
            request.session(githubSession()).header(HttpHeaders.AUTHORIZATION, "Bearer " + authenticationSource);
        } else if (authenticationSource.equals("no-role")) {
            when(jwtDecoder.decode(authenticationSource)).thenReturn(Jwt.withTokenValue(authenticationSource).header("alg", "RS256")
                    .issuer("https://issuer.example").subject("cat").claim("scope", "ADMIN").build());
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + authenticationSource);
            expected = 403;
        }
        mockMvc.perform(request)
                .andExpect(status().is(expected))
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
        verifyNoInteractions(orderRepository, buyerIdentityRepository);
    }

    private MockHttpServletRequestBuilder authenticate(MockHttpServletRequestBuilder request, String authenticationSource) {
        request.contextPath(CONTEXT_PATH);
        if (authenticationSource.equals("github")) {
            return request.session(githubSession());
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

    private static Order order(UUID id, UUID buyerId) {
        return Order.builder()
                .id(id)
                .buyerId(buyerId)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z"))
                .items(List.of(OrderItem.builder()
                        .productId(ORDER_ID)
                        .productName("Equipment")
                        .unitPrice(new Money(Currency.getInstance("USD"), BigDecimal.TEN))
                        .quantity(new Quantity(2))
                        .build()))
                .build();
    }
}
