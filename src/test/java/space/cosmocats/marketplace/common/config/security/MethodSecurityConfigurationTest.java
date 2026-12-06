package space.cosmocats.marketplace.common.config.security;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MethodSecurityConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(MethodSecurityConfiguration.class, ProbeConfiguration.class);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Rejects a direct service call without authentication")
    void shouldRejectServiceCallWithoutAuthentication() {
        contextRunner.run(context -> assertThatThrownBy(context.getBean(ProtectedService.class)::adminOperation)
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class));
    }

    @ParameterizedTest(name = "role={0}")
    @ValueSource(strings = {"USER", "ADMIN"})
    @DisplayName("Applies the required role through the Spring service proxy")
    void shouldEnforceRoleOnServiceProxy(String role) {
        var authentication = new UsernamePasswordAuthenticationToken("test-cat", null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        var securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(authentication);
        SecurityContextHolder.setContext(securityContext);

        contextRunner.run(context -> {
            var service = context.getBean(ProtectedService.class);
            if (role.equals("ADMIN")) {
                assertThat(service.adminOperation()).isEqualTo("allowed");
            } else {
                assertThatThrownBy(service::adminOperation).isInstanceOf(AccessDeniedException.class);
            }
        });
    }

    @Test
    @DisplayName("Disables method security in the no-auth profile")
    void shouldNotEnableMethodSecurityInNoAuthProfile() {
        contextRunner.withInitializer(context -> context.getEnvironment().setActiveProfiles("no-auth"))
                .run(context -> {
                    assertThat(context).doesNotHaveBean(MethodSecurityConfiguration.class);
                    assertThat(context.getBean(ProtectedService.class).adminOperation()).isEqualTo("allowed");
                });
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeConfiguration {
        @Bean
        ProtectedService protectedService() {
            return new ProtectedService();
        }
    }

    static class ProtectedService {
        @PreAuthorize("hasRole('ADMIN')")
        public String adminOperation() {
            return "allowed";
        }
    }
}
