package space.cosmocats.marketplace.common.config.security;

import jakarta.servlet.DispatcherType;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.util.matcher.DispatcherTypeRequestMatcher;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;

@Profile("no-auth")
@Configuration(proxyBeanMethods = false)
public class NoAuthSecurityConfiguration {

    @Bean
    @Order(1)
    SecurityFilterChain noAuthSecurityFilterChain(HttpSecurity http) {
        return http
                // Local anonymous API: neither cookie authentication nor browser login is enabled.
                .csrf(AbstractHttpConfigurer::disable) // NOSONAR
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/api/**").permitAll()
                        .requestMatchers(new AndRequestMatcher(
                                new DispatcherTypeRequestMatcher(DispatcherType.ERROR),
                                PathPatternRequestMatcher.withDefaults().matcher("/error")
                        )).permitAll()
                        .anyRequest().denyAll())
                .build();
    }

}
