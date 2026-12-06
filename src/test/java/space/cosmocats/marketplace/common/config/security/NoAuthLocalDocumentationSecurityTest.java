package space.cosmocats.marketplace.common.config.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.beans.factory.annotation.Autowired;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("no-auth")
@Import({NoAuthSecurityConfiguration.class, ApiSecurityConfigurationTest.ProbeController.class})
class NoAuthLocalDocumentationSecurityTest extends AbstractLocalDocumentationSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("Keeps the no-auth API public when local documentation is enabled")
    void shouldKeepNoAuthApiPublic() throws Exception {
        mockMvc.perform(get("/marketplace/api/security-probe").contextPath("/marketplace"))
                .andExpect(status().isOk());
    }
}
