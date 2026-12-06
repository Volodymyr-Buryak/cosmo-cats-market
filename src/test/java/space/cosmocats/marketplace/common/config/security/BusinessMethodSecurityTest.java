package space.cosmocats.marketplace.common.config.security;

import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import space.cosmocats.marketplace.order.domain.model.Order;
import space.cosmocats.marketplace.product.domain.model.Product;
import space.cosmocats.marketplace.product.domain.model.Category;
import space.cosmocats.marketplace.order.domain.model.OrderStatus;
import space.cosmocats.marketplace.product.domain.model.value.Money;
import space.cosmocats.marketplace.order.domain.model.value.OrderItem;
import space.cosmocats.marketplace.product.domain.model.value.Quantity;
import space.cosmocats.marketplace.auth.application.CurrentBuyerService;
import space.cosmocats.marketplace.order.application.service.OrderService;
import space.cosmocats.marketplace.order.domain.repository.OrderRepository;
import space.cosmocats.marketplace.product.application.service.ProductService;
import space.cosmocats.marketplace.product.application.service.CategoryService;
import space.cosmocats.marketplace.product.domain.repository.ProductRepository;
import space.cosmocats.marketplace.order.application.command.CreateOrderCommand;
import space.cosmocats.marketplace.order.application.service.OrderReportService;
import space.cosmocats.marketplace.product.domain.repository.CategoryRepository;
import space.cosmocats.marketplace.common.security.CurrentBuyerTestConfiguration;
import space.cosmocats.marketplace.order.domain.repository.OrderReportRepository;
import space.cosmocats.marketplace.auth.domain.repository.BuyerIdentityRepository;
import space.cosmocats.marketplace.order.application.service.impl.OrderServiceImpl;
import space.cosmocats.marketplace.order.application.exception.OrderNotFoundException;
import space.cosmocats.marketplace.product.application.service.impl.ProductServiceImpl;
import space.cosmocats.marketplace.product.application.service.impl.CategoryServiceImpl;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BusinessMethodSecurityTest {

    private static final UUID BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_BUYER_ID = UUID.fromString("50000000-0000-4000-8000-000000000002");
    private static final UUID ID = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID CATEGORY_ID = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(MethodSecurityConfiguration.class, Services.class);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"anonymous", "github", "USER", "scope"})
    @DisplayName("Rejects direct administrative calls before repository access")
    void shouldRejectDirectAdminCallsBeforeRepositoryAccess(String authenticationSource) {
        authenticate(authenticationSource);
        contextRunner.run(context -> {
            ProductService productService = context.getBean(ProductService.class);
            CategoryService categoryService = context.getBean(CategoryService.class);
            OrderService orderService = context.getBean(OrderService.class);
            OrderReportService orderReportService = context.getBean(OrderReportService.class);
            List<Runnable> operations = List.of(
                    () -> productService.createProduct(product()), () -> productService.updateProduct(product()),
                    () -> productService.deleteProduct(ID), () -> categoryService.createCategory(category()),
                    () -> categoryService.updateCategory(category()), () -> categoryService.deleteCategory(CATEGORY_ID),
                    orderService::getAllOrders, () -> orderService.getOrderById(ID),
                    () -> orderService.updateStatus(ID, OrderStatus.PAID), () -> orderService.updateOrder(order(BUYER_ID)),
                    () -> orderService.deleteOrder(ID), () -> orderReportService.getPopularProducts(10));
            for (Runnable operation : operations) {
                Class<? extends RuntimeException> expected = (authenticationSource.equals("anonymous"))
                        ? AuthenticationCredentialsNotFoundException.class
                        : AccessDeniedException.class;
                assertThatThrownBy(operation::run).isInstanceOf(expected);
            }
            verifyNoInteractions(context.getBean(ProductRepository.class), context.getBean(CategoryRepository.class),
                    context.getBean(OrderRepository.class), context.getBean(OrderReportRepository.class),
                    context.getBean(BuyerIdentityRepository.class));
        });
    }

    @Test
    @DisplayName("Allows ADMIN to invoke administrative services directly")
    void shouldAllowAdminToInvokeAdministrativeServices() {
        authenticate("ADMIN");
        contextRunner.run(context -> {
            var productRepository = context.getBean(ProductRepository.class);
            var categoryRepository = context.getBean(CategoryRepository.class);
            var orderRepository = context.getBean(OrderRepository.class);
            when(categoryRepository.findById(CATEGORY_ID)).thenReturn(Optional.of(category()));
            when(productRepository.findById(ID)).thenReturn(Optional.empty()).thenReturn(Optional.of(product()));
            when(productRepository.save(any())).thenReturn(product());
            when(productRepository.update(any())).thenReturn(Optional.of(product()));
            when(productRepository.deleteById(ID)).thenReturn(true);
            var productService = context.getBean(ProductService.class);
            assertThat(productService.createProduct(product())).isEqualTo(product());
            assertThat(productService.updateProduct(product())).isEqualTo(product());
            productService.deleteProduct(ID);

            when(categoryRepository.findById(CATEGORY_ID)).thenReturn(Optional.empty()).thenReturn(Optional.of(category()));
            when(categoryRepository.create(any())).thenReturn(category());
            when(categoryRepository.update(any())).thenReturn(Optional.of(category()));
            when(categoryRepository.deleteById(CATEGORY_ID)).thenReturn(true);
            var categoryService = context.getBean(CategoryService.class);
            assertThat(categoryService.createCategory(category())).isEqualTo(category());
            assertThat(categoryService.updateCategory(category())).isEqualTo(category());
            categoryService.deleteCategory(CATEGORY_ID);

            when(orderRepository.findAll()).thenReturn(List.of(order(OTHER_BUYER_ID)));
            when(orderRepository.findById(ID)).thenReturn(Optional.of(order(OTHER_BUYER_ID)));
            when(orderRepository.findByIdForUpdate(ID)).thenAnswer(invocation -> Optional.of(order(OTHER_BUYER_ID)));
            when(orderRepository.updateStatus(ID, OrderStatus.PAID)).thenReturn(true);
            when(orderRepository.deleteById(ID)).thenReturn(true);
            var orderService = context.getBean(OrderService.class);
            assertThat(orderService.getAllOrders()).hasSize(1);
            assertThat(orderService.getOrderById(ID).getBuyerId()).isEqualTo(OTHER_BUYER_ID);
            assertThat(orderService.updateStatus(ID, OrderStatus.PAID).getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(orderService.updateOrder(order(OTHER_BUYER_ID)).getBuyerId()).isEqualTo(OTHER_BUYER_ID);
            orderService.deleteOrder(ID);
            assertThat(context.getBean(OrderReportService.class).getPopularProducts(10)).isEmpty();
            verify(context.getBean(OrderReportRepository.class)).findPopularProducts(any(), eq(10));
            verifyNoInteractions(context.getBean(BuyerIdentityRepository.class));
        });
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"github", "USER", "ADMIN"})
    @DisplayName("Requires the current buyer for both order creation overloads, including ADMIN")
    void shouldRequireOwnBuyerForBothCreationOverloads(String authenticationSource) {
        authenticate(authenticationSource);
        contextRunner.run(context -> {
            when(context.getBean(BuyerIdentityRepository.class).getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
            var orderRepository = context.getBean(OrderRepository.class);
            when(orderRepository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));
            when(context.getBean(ProductRepository.class).findById(ID)).thenReturn(Optional.of(product()));
            var orderService = context.getBean(OrderService.class);
            assertThat(orderService.createOrder(command(BUYER_ID)).getBuyerId()).isEqualTo(BUYER_ID);
            assertThat(orderService.createOrder(order(BUYER_ID)).getBuyerId()).isEqualTo(BUYER_ID);
            clearInvocations(orderRepository, context.getBean(ProductRepository.class));

            assertThatThrownBy(() -> orderService.createOrder(command(OTHER_BUYER_ID))).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> orderService.createOrder(order(OTHER_BUYER_ID))).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(orderRepository, context.getBean(ProductRepository.class));
        });
    }

    @ParameterizedTest(name = "authenticationSource={0}")
    @ValueSource(strings = {"github", "USER"})
    @DisplayName("Rejects another buyer ID in direct service queries")
    void shouldRejectAnotherBuyerInDirectOrderQueries(String authenticationSource) {
        authenticate(authenticationSource);
        contextRunner.run(context -> {
            when(context.getBean(BuyerIdentityRepository.class).getOrCreateBuyerId(any())).thenReturn(BUYER_ID);
            var orderRepository = context.getBean(OrderRepository.class);
            when(orderRepository.findByBuyerId(BUYER_ID)).thenReturn(List.of(order(BUYER_ID)));
            when(orderRepository.findByIdAndBuyerId(ID, BUYER_ID)).thenReturn(Optional.of(order(BUYER_ID)));
            var orderService = context.getBean(OrderService.class);
            assertThat(orderService.getOrdersByBuyerId(BUYER_ID)).hasSize(1);
            assertThat(orderService.getOrderByIdForBuyer(ID, BUYER_ID).getBuyerId()).isEqualTo(BUYER_ID);
            clearInvocations(orderRepository);

            assertThatThrownBy(() -> orderService.getOrdersByBuyerId(OTHER_BUYER_ID)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> orderService.getOrderByIdForBuyer(ID, OTHER_BUYER_ID)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(orderRepository);
            assertThatThrownBy(() -> orderService.getOrderByIdForBuyer(OTHER_BUYER_ID, BUYER_ID)).isInstanceOf(OrderNotFoundException.class);
        });
    }

    @Test
    @DisplayName("Keeps catalog reads public and disables service guards in no-auth")
    void shouldKeepCatalogPublicAndDisableGuardsInNoAuthProfile() {
        contextRunner.run(context -> {
            when(context.getBean(ProductRepository.class).findById(ID)).thenReturn(Optional.of(product()));
            when(context.getBean(CategoryRepository.class).findById(CATEGORY_ID)).thenReturn(Optional.of(category()));
            assertThat(context.getBean(ProductService.class).getProductById(ID)).isEqualTo(product());
            assertThat(context.getBean(CategoryService.class).getCategoryById(CATEGORY_ID)).isEqualTo(category());
        });
        contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles("no-auth")).run(context -> {
            assertThat(context).doesNotHaveBean(CurrentBuyerService.class);
            when(context.getBean(ProductRepository.class).deleteById(ID)).thenReturn(true);
            context.getBean(ProductService.class).deleteProduct(ID);
            when(context.getBean(OrderRepository.class).create(any())).thenReturn(order(OTHER_BUYER_ID));
            assertThat(context.getBean(OrderService.class).createOrder(order(OTHER_BUYER_ID)).getBuyerId()).isEqualTo(OTHER_BUYER_ID);
        });
    }

    private static void authenticate(String authenticationSource) {
        SecurityContextHolder.clearContext();
        if (authenticationSource.equals("anonymous")) {
            return;
        }
        String role = (authenticationSource.equals("github")) ? "USER" : authenticationSource;
        String authority = (authenticationSource.equals("scope")) ? "SCOPE_ADMIN" : "ROLE_" + role;
        var authorities = List.of(new SimpleGrantedAuthority(authority));
        if (authenticationSource.equals("github")) {
            var user = new DefaultOAuth2User(authorities, Map.of("id", 101L, "login", "cat"), "id");
            SecurityContextHolder.getContext().setAuthentication(new OAuth2AuthenticationToken(user, authorities, "github"));
        } else {
            var jwt = Jwt.withTokenValue("test-token").header("alg", "RS256")
                    .issuer("https://issuer.example").subject(authenticationSource).build();
            SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, authorities));
        }
    }

    private static Product product() {
        return Product.builder()
                .id(ID)
                .name("Blue Star")
                .description("Equipment")
                .categoryId(CATEGORY_ID)
                .stock(new Quantity(10))
                .price(new Money(Currency.getInstance("USD"), BigDecimal.TEN))
                .build();
    }

    private static Category category() {
        return Category.builder()
                .id(CATEGORY_ID)
                .name("Equipment")
                .description("Equipment")
                .build();
    }

    private static CreateOrderCommand command(UUID buyerId) {
        return new CreateOrderCommand(buyerId, List.of(new CreateOrderCommand.Item(ID, 2)));
    }

    private static Order order(UUID buyerId) {
        return Order.builder()
                .id(ID)
                .buyerId(buyerId)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z"))
                .items(List.of(OrderItem.builder()
                        .productId(ID)
                        .productName("Blue Star")
                        .unitPrice(product().getPrice())
                        .quantity(new Quantity(2))
                        .build()))
                .build();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ProductServiceImpl.class, CategoryServiceImpl.class, OrderServiceImpl.class,
            OrderReportService.class, CurrentBuyerTestConfiguration.class})
    static class Services {
        @Bean
        ProductRepository productRepository() {
            return mock(ProductRepository.class);
        }

        @Bean
        CategoryRepository categoryRepository() {
            return mock(CategoryRepository.class);
        }

        @Bean
        OrderRepository orderRepository() {
            return mock(OrderRepository.class);
        }

        @Bean
        OrderReportRepository orderReportRepository() {
            return mock(OrderReportRepository.class);
        }

        @Bean
        BuyerIdentityRepository buyerIdentityRepository() {
            return mock(BuyerIdentityRepository.class);
        }
    }
}
