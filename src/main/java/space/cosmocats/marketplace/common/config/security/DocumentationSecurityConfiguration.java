package space.cosmocats.marketplace.common.config.security;

import org.springframework.http.HttpMethod;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.Environment;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;

@Configuration(proxyBeanMethods = false)
public class DocumentationSecurityConfiguration {

    private static final String[] DOCUMENTATION_PATHS = {
            "/api-specs/**",
            "/v3/api-docs",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/swagger-ui.html",
            "/v3/api-docs.yaml"
    };

    @Bean
    @Order(0)
    SecurityFilterChain documentationSecurityFilterChain(HttpSecurity http, Environment environment) {
        return http
                .securityMatcher(DOCUMENTATION_PATHS)
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(authorize -> {
                    if (environment.acceptsProfiles(Profiles.of("local"))) {
                        authorize.requestMatchers(HttpMethod.GET, DOCUMENTATION_PATHS).permitAll()
                                .requestMatchers(HttpMethod.HEAD, DOCUMENTATION_PATHS).permitAll();
                    }
                    authorize.anyRequest().denyAll();
                })
                .build();
    }

}
