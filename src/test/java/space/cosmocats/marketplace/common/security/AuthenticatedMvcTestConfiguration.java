package space.cosmocats.marketplace.common.security;

import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@TestConfiguration(proxyBeanMethods = false)
public class AuthenticatedMvcTestConfiguration {

    @Bean
    MockMvcBuilderCustomizer authenticatedRequests() {
        return builder -> builder.defaultRequest(get("/")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .with(csrf().asHeader()));
    }

}
