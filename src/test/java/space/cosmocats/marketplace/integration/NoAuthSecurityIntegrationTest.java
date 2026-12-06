package space.cosmocats.marketplace.integration;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.core.env.Environment;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import tools.jackson.databind.ObjectMapper;

import space.cosmocats.marketplace.MarketplaceApplication;
import space.cosmocats.marketplace.auth.web.controller.CsrfController;
import space.cosmocats.marketplace.auth.web.controller.BuyerController;
import space.cosmocats.marketplace.auth.application.CurrentBuyerService;
import space.cosmocats.marketplace.auth.web.controller.ProfileController;
import space.cosmocats.marketplace.order.application.service.OrderService;
import space.cosmocats.marketplace.common.config.security.ApiSecurityConfiguration;
import space.cosmocats.marketplace.common.config.security.MethodSecurityConfiguration;
import space.cosmocats.marketplace.common.config.security.BrowserSecurityConfiguration;
import space.cosmocats.marketplace.order.application.service.impl.NoAuthOrderQueryService;
import space.cosmocats.marketplace.auth.persistence.repository.BuyerIdentityRepositoryAdapter;
import space.cosmocats.marketplace.order.application.service.impl.AuthenticatedOrderQueryService;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@ActiveProfiles({"test", "no-auth", "github"})
@SpringBootTest(classes = MarketplaceApplication.class, properties = {
        "GITHUB_CLIENT_ID=", "GITHUB_CLIENT_SECRET=",
        "JWT_JWK_SET_URI=http://127.0.0.1:1/unavailable-jwks", "JWT_ISSUER=http://127.0.0.1:1"
})
@AutoConfigureMockMvc
@Transactional
class NoAuthSecurityIntegrationTest extends PostgreSqlIntegrationTest {

    private static final String CONTEXT_PATH = "/marketplace";
    private static final String ORDERS_PATH = CONTEXT_PATH + "/api/v1/orders";
    private static final String PRODUCT_ID = "30000000-0000-4000-8000-000000000001";
    private static final UUID FIRST_BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000091");
    private static final UUID SECOND_BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000092");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private Environment environment;

    @Autowired
    private OrderService orderService;

    @Test
    @DisplayName("Starts no-auth without GitHub credentials or external identity services")
    void shouldStartWithoutExternalAuthenticationInNoAuthProfile() {
        assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
        assertThat(environment.getActiveProfiles()).contains("no-auth").doesNotContain("local");
        assertThat(applicationContext.getBeansOfType(JwtDecoder.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(ClientRegistrationRepository.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(CurrentBuyerService.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(BuyerIdentityRepositoryAdapter.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(AuthenticatedOrderQueryService.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(NoAuthOrderQueryService.class)).hasSize(1);
        assertThat(applicationContext.getBeansOfType(MethodSecurityConfiguration.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(ApiSecurityConfiguration.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(BrowserSecurityConfiguration.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(ProfileController.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(CsrfController.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(BuyerController.class)).isEmpty();
    }

    @Test
    @DisplayName("Allows anonymous order operations with client-provided buyer IDs in no-auth")
    void shouldAllowAnonymousOrderOperationsInNoAuthProfile() throws Exception {
        String first = createOrder(FIRST_BUYER_ID);
        String second = createOrder(SECOND_BUYER_ID);

        mockMvc.perform(get(ORDERS_PATH).contextPath(CONTEXT_PATH).header(HttpHeaders.AUTHORIZATION, "Bearer ignored-in-no-auth"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get(ORDERS_PATH + "/" + second).contextPath(CONTEXT_PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buyerId").value(SECOND_BUYER_ID.toString()));
        mockMvc.perform(head(ORDERS_PATH + "/" + first).contextPath(CONTEXT_PATH))
                .andExpect(status().isOk());

        mockMvc.perform(patch(ORDERS_PATH + "/" + first + "/status").contextPath(CONTEXT_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PAID\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/reports/popular-products").contextPath(CONTEXT_PATH))
                .andExpect(status().isOk());
        mockMvc.perform(delete(ORDERS_PATH + "/" + second).contextPath(CONTEXT_PATH))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(ORDERS_PATH + "/" + first).contextPath(CONTEXT_PATH))
                .andExpect(status().isConflict());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(orderService.getAllOrders()).hasSize(1);
        assertThat(orderService.getOrderById(UUID.fromString(first)).getBuyerId()).isEqualTo(FIRST_BUYER_ID);
    }

    @Test
    @DisplayName("Allows anonymous catalog writes while retaining request validation")
    void shouldAllowAnonymousCatalogWritesAndRetainValidation() throws Exception {
        var categoryResponse = mockMvc.perform(post(CONTEXT_PATH + "/api/v1/categories").contextPath(CONTEXT_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"No auth category\",\"description\":\"Local catalog category\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
        String categoryId = objectMapper.readTree(categoryResponse.getContentAsString()).path("id").asText();
        var productResponse = mockMvc.perform(post(CONTEXT_PATH + "/api/v1/products").contextPath(CONTEXT_PATH)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name":"Local Star Lamp","description":"A local star lamp for profile testing.",
                                 "price":10,"currency":"USD","stock":5,"categoryId":"%s"}
                                """.formatted(categoryId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse();
        String productId = objectMapper.readTree(productResponse.getContentAsString()).path("id").asText();
        mockMvc.perform(delete(CONTEXT_PATH + "/api/v1/products/" + productId).contextPath(CONTEXT_PATH))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(CONTEXT_PATH + "/api/v1/categories/" + categoryId).contextPath(CONTEXT_PATH))
                .andExpect(status().isNoContent());
        mockMvc.perform(post(ORDERS_PATH).contextPath(CONTEXT_PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest(name = "path={0}")
    @ValueSource(strings = {"/api-specs/order-api.yml", "/swagger-ui/index.html", "/v3/api-docs",
            "/profile", "/login", "/csrf", "/oauth2/authorization/github", "/error", "/unknown"})
    @DisplayName("Rejects non-local documentation and browser login routes in no-auth")
    void shouldDenyNonLocalDocumentationAndBrowserRoutesInNoAuthProfile(String path) throws Exception {
        mockMvc.perform(get(CONTEXT_PATH + path).contextPath(CONTEXT_PATH))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }

    private String createOrder(UUID buyerId) throws Exception {
        var result = mockMvc.perform(post(ORDERS_PATH).contextPath(CONTEXT_PATH).contentType(MediaType.APPLICATION_JSON).content("""
                        {"buyerId":"%s","items":[{"productId":"%s","quantity":1}]}
                        """.formatted(buyerId, PRODUCT_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.buyerId").value(buyerId.toString()))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("id").asText();
    }
}
