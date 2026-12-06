package space.cosmocats.marketplace.common.config.security;

import java.util.List;
import java.util.UUID;
import java.util.Currency;
import java.util.Optional;
import java.math.BigDecimal;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import space.cosmocats.marketplace.common.pagination.PageResult;
import space.cosmocats.marketplace.product.domain.model.Product;
import space.cosmocats.marketplace.product.domain.model.Category;
import space.cosmocats.marketplace.product.domain.model.value.Money;
import space.cosmocats.marketplace.product.domain.model.value.Quantity;
import space.cosmocats.marketplace.product.web.mapper.ProductMapperImpl;
import space.cosmocats.marketplace.product.web.mapper.CategoryMapperImpl;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;
import space.cosmocats.marketplace.product.web.controller.ProductController;
import space.cosmocats.marketplace.product.web.controller.CategoryController;
import space.cosmocats.marketplace.product.application.service.ProductService;
import space.cosmocats.marketplace.product.application.service.CategoryService;

import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@ActiveProfiles("test")
@WebMvcTest({ProductController.class, CategoryController.class})
@Import({ApiSecurityConfiguration.class, ProductMapperImpl.class, CategoryMapperImpl.class, ApiProblemFactory.class})
class CatalogSecurityTest {

    private static final UUID ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final String CONTEXT_PATH = "/marketplace";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private CategoryService categoryService;

    @BeforeEach
    void prepareCatalog() {
        var category = Category.builder().id(ID).name("Equipment").description("Space equipment").build();
        var product = Product.builder().id(ID).name("Star helmet").description("Space equipment")
                .price(new Money(Currency.getInstance("USD"), BigDecimal.TEN))
                .stock(new Quantity(3)).categoryId(ID).build();
        when(productService.getAllProducts(any())).thenReturn(PageResult.<Product>builder()
                .content(List.of(product)).size(20).totalElements(1).totalPages(1).build());
        when(productService.getProductById(ID)).thenReturn(product);
        when(categoryService.getAllCategories()).thenReturn(List.of(category));
        when(categoryService.getCategoryById(ID)).thenReturn(category);
        when(categoryService.findCategoryByName("Equipment")).thenReturn(Optional.of(category));
    }

    @ParameterizedTest(name = "method={0}, path={1}")
    @MethodSource("catalogRequests")
    @DisplayName("Allows anonymous GET and HEAD requests to the public catalog")
    void shouldAllowAnonymousCatalogRead(HttpMethod method, String path) throws Exception {
        mockMvc.perform(request(method, CONTEXT_PATH + path).contextPath(CONTEXT_PATH))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.WWW_AUTHENTICATE))
                .andExpect(response -> assertThat(response.getRequest().getSession(false)).isNull());

        verifyNoInteractions(jwtDecoder);
    }

    static Stream<Arguments> catalogRequests() {
        return Stream.of(HttpMethod.GET, HttpMethod.HEAD).flatMap(method -> Stream.of(
                "/api/v1/products", "/api/v1/products/" + ID,
                "/api/v1/categories", "/api/v1/categories/" + ID,
                "/api/v1/categories/by-name?name=Equipment"
        ).map(path -> Arguments.of(method, path)));
    }

    @ParameterizedTest(name = "method={0}, path={1}")
    @CsvSource({
            "POST, /api/v1/products",
            "PUT, /api/v1/products/10000000-0000-4000-8000-000000000001",
            "DELETE, /api/v1/products/10000000-0000-4000-8000-000000000001",
            "POST, /api/v1/categories",
            "PUT, /api/v1/categories/10000000-0000-4000-8000-000000000001",
            "DELETE, /api/v1/categories/10000000-0000-4000-8000-000000000001",
            "PATCH, /api/v1/categories/10000000-0000-4000-8000-000000000001"
    })
    @DisplayName("Rejects anonymous catalog writes without CSRF")
    void shouldRejectCatalogWritesWithoutAuthenticationOrCsrf(String method, String path) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), CONTEXT_PATH + path)
                        .contextPath(CONTEXT_PATH))
                .andExpect(status().isForbidden());

        verifyNoInteractions(productService, categoryService, jwtDecoder);
    }

    @ParameterizedTest(name = "path={0}")
    @ValueSource(strings = {
            "/api/v1/orders", "/api/v1/reports/popular-products",
            "/api/v1/products/10000000-0000-4000-8000-000000000001/private",
            "/api/v1/categories/10000000-0000-4000-8000-000000000001/private"
    })
    @DisplayName("Does not expose protected or unknown paths through catalog matchers")
    void shouldNotMakeOtherApiPathsPublic(String path) throws Exception {
        mockMvc.perform(get(CONTEXT_PATH + path).contextPath(CONTEXT_PATH))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(productService, categoryService, jwtDecoder);
    }

    @Test
    @DisplayName("Rejects an invalid Bearer token even on a public catalog route")
    void shouldRejectInvalidBearerTokenEvenOnPublicCatalog() throws Exception {
        when(jwtDecoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid test token"));

        mockMvc.perform(get(CONTEXT_PATH + "/api/v1/products").contextPath(CONTEXT_PATH)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(productService, categoryService);
    }
}
