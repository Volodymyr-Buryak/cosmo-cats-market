package space.cosmocats.marketplace.common.config.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LocalDocumentationSecurityTest extends AbstractLocalDocumentationSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("Keeps the protected API authenticated when local documentation is public")
    void shouldNotMakeProtectedApiPublic() throws Exception {
        mockMvc.perform(get("/marketplace/api/v1/orders").contextPath("/marketplace"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    }
}
