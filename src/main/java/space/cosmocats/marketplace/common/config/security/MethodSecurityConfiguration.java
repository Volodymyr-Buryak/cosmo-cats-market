package space.cosmocats.marketplace.common.config.security;

import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

@Profile("!no-auth")
@EnableMethodSecurity
@Configuration(proxyBeanMethods = false)
public class MethodSecurityConfiguration { }
