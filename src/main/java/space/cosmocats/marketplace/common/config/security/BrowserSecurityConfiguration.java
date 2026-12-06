package space.cosmocats.marketplace.common.config.security;

import org.springframework.http.HttpMethod;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import space.cosmocats.marketplace.common.web.error.handler.GithubAuthenticationFailureHandler;

@Profile("github & !no-auth")
@Configuration(proxyBeanMethods = false)
public class BrowserSecurityConfiguration {

    private static final String LOGIN_STYLESHEET_PATH = "/default-ui.css";

    private static final String[] BROWSER_PATHS = {
            "/csrf",
            "/login",
            "/logout",
            "/profile",
            "/login/oauth2/code/github",
            "/oauth2/authorization/github"
    };

    @Bean
    @Order(3)
    SecurityFilterChain browserSecurityFilterChain(HttpSecurity http) {
        return http
                .securityMatchers(matchers -> matchers
                        .requestMatchers(BROWSER_PATHS)
                        .requestMatchers(HttpMethod.GET, LOGIN_STYLESHEET_PATH)
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                )
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, LOGIN_STYLESHEET_PATH).permitAll()
                        .anyRequest().authenticated()
                )
                .oauth2Login(login -> login
                        .defaultSuccessUrl("/profile")
                        .userInfoEndpoint(userInfo -> userInfo
                                .userAuthoritiesMapper(new GithubAuthoritiesMapper())
                        )
                        .withObjectPostProcessor(new ObjectPostProcessor<OAuth2LoginAuthenticationFilter>() {
                            @Override
                            public <O extends OAuth2LoginAuthenticationFilter> O postProcess(O filter) {
                                filter.setAuthenticationFailureHandler(new GithubAuthenticationFailureHandler());
                                return filter;
                            }
                        })
                )
                .logout(logout -> logout.logoutSuccessUrl("/login?logout"))
                .build();
    }

}
