package space.cosmocats.marketplace.common.config.security;

import jakarta.servlet.DispatcherType;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpHeaders;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.Customizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.util.matcher.DispatcherTypeRequestMatcher;
import space.cosmocats.marketplace.common.web.error.handler.ApiSecurityErrorHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;

@EnableWebSecurity
@Profile("!no-auth")
@Configuration(proxyBeanMethods = false)
public class ApiSecurityConfiguration {

    private static final String[] PUBLIC_CATALOG_PATHS = {
            "/api/v1/products",
            "/api/v1/categories",
            "/api/v1/products/{id}",
            "/api/v1/categories/{id}",
            "/api/v1/categories/by-name"
    };

    private static final String[] ADMIN_API_PATHS = {
            "/api/v1/orders/**",
            "/api/v1/reports/**",
            "/api/v1/products/**",
            "/api/v1/categories/**"
    };

    private static final String[] READ_ORDER_PATHS = {
            "/api/v1/orders",
            "/api/v1/orders/{id}"
    };

    @Bean
    @Order(1)
    SecurityFilterChain apiSecurityFilterChain(
            HttpSecurity http,
            ApiSecurityErrorHandler securityErrorHandler,
            JwtAuthenticationConverter jwtAuthenticationConverter
    ) {
        return configureApiAccess(http, securityErrorHandler)
                .securityMatcher(new AndRequestMatcher(
                        PathPatternRequestMatcher.withDefaults().matcher("/api/**"),
                        request -> request.getHeader(HttpHeaders.AUTHORIZATION) != null))

                // This chain never loads cookie authentication. Unsupported Authorization also fails closed.
                .csrf(AbstractHttpConfigurer::disable) // NOSONAR

                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .accessDeniedHandler(securityErrorHandler)
                        .authenticationEntryPoint(securityErrorHandler)
                        .withObjectPostProcessor(new ObjectPostProcessor<BearerTokenAuthenticationFilter>() {
                            @Override
                            public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
                                filter.setAuthenticationFailureHandler(securityErrorHandler::commence);
                                return filter;
                            }
                        })
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter))
                )
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain sessionApiSecurityFilterChain(HttpSecurity http, ApiSecurityErrorHandler securityErrorHandler) {
        return configureApiAccess(http, securityErrorHandler)
                .securityMatcher("/api/**")
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.NEVER))
                .csrf(Customizer.withDefaults())
                .build();
    }

    @Bean
    @Order(4)
    SecurityFilterChain fallbackSecurityFilterChain(HttpSecurity http) {
        return http
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(new AndRequestMatcher(
                                new DispatcherTypeRequestMatcher(DispatcherType.ERROR),
                                PathPatternRequestMatcher.withDefaults().matcher("/error")
                        )).permitAll()
                        .anyRequest().denyAll()
                )
                .build();
    }

    private static HttpSecurity configureApiAccess(HttpSecurity http, ApiSecurityErrorHandler securityErrorHandler) {
        return http
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, PUBLIC_CATALOG_PATHS).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PUBLIC_CATALOG_PATHS).permitAll()
                        .requestMatchers("/api/v1/buyers/me").hasAnyRole("USER", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/orders").hasAnyRole("USER", "ADMIN")
                        .requestMatchers(HttpMethod.GET, READ_ORDER_PATHS).hasAnyRole("USER", "ADMIN")
                        .requestMatchers(HttpMethod.HEAD, READ_ORDER_PATHS).hasAnyRole("USER", "ADMIN")
                        .requestMatchers(ADMIN_API_PATHS).hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .exceptionHandling(exceptions -> exceptions
                        .accessDeniedHandler(securityErrorHandler)
                        .authenticationEntryPoint(securityErrorHandler)
                );
    }

}
