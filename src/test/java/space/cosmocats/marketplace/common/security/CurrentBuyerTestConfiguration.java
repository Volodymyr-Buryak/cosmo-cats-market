package space.cosmocats.marketplace.common.security;

import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.boot.test.context.TestConfiguration;

import space.cosmocats.marketplace.auth.application.CurrentBuyerService;

@TestConfiguration(proxyBeanMethods = false)
@ComponentScan(basePackageClasses = CurrentBuyerService.class, useDefaultFilters = false,
        includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = CurrentBuyerService.class))
public class CurrentBuyerTestConfiguration {
}
