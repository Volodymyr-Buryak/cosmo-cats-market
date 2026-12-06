package space.cosmocats.marketplace.common.config.security;

import java.net.URI;
import java.util.List;
import java.time.Duration;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.liquibase.autoconfigure.LiquibaseAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;

import tools.jackson.databind.ObjectMapper;

import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;
import space.cosmocats.marketplace.common.web.error.handler.ApiSecurityErrorHandler;

import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles({"test", "github"})
@SpringBootTest(classes = {ErrorDispatchHttpTest.TestApplication.class, ApiSecurityConfiguration.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "GITHUB_CLIENT_ID=test-client", "GITHUB_CLIENT_SECRET=test-secret"})
class ErrorDispatchHttpTest {

    private static final String ERROR_DETAIL = "canary-container-error-detail";
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @AfterAll
    static void closeHttpClient() {
        HTTP_CLIENT.close();
    }

    @ParameterizedTest(name = "status={0}")
    @ValueSource(ints = {404, 500})
    @DisplayName("Preserves the container error status without exposing internal details")
    void shouldPreserveContainerErrorStatusAndHideDetails(int status) throws Exception {
        var response = HTTP_CLIENT.send(request("/api/v1/products?status=" + status + "&message=true&trace=true&errors=true")
                .GET().build(), HttpResponse.BodyHandlers.ofString());

        assertSafeContainerError(response, status, "/marketplace/api/v1/products");
    }

    @Test
    @DisplayName("Preserves an authenticated POST error without requiring CSRF on the error dispatch")
    void shouldPreserveErrorFromAuthenticatedPostWithoutRequiringCsrfOnErrorDispatch() throws Exception {
        when(jwtDecoder.decode("admin-token")).thenReturn(Jwt.withTokenValue("admin-token").header("alg", "RS256")
                .subject("test-cat").claim("roles", List.of("ADMIN")).build());

        var response = HTTP_CLIENT.send(request("/api/v1/products")
                .header("Authorization", "Bearer admin-token").POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertSafeContainerError(response, 409, "/marketplace/api/v1/products");
    }

    @ParameterizedTest(name = "path={0}")
    @ValueSource(strings = {"/error", "/unknown", "/login/unknown", "/oauth2/unknown"})
    @DisplayName("Rejects direct or unknown routes without a redirect loop")
    void shouldDenyDirectOrUnknownRoutesWithoutRedirectLoop(String path) throws Exception {
        var response = HTTP_CLIENT.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());

        assertSafeContainerError(response, 403, "/marketplace" + path);
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/marketplace" + path))
                .timeout(Duration.ofSeconds(10)).header("Accept", "application/json");
    }

    private void assertSafeContainerError(HttpResponse<String> response, int status, String path) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Location")).isEmpty();
        assertThat(response.body()).doesNotContain(ERROR_DETAIL);
        var problem = objectMapper.readTree(response.body());
        assertThat(problem.path("status").asInt()).isEqualTo(status);
        assertThat(problem.path("path").asText()).isEqualTo(path);
        assertThat(problem.has("message")).isFalse();
        assertThat(problem.has("exception")).isFalse();
        assertThat(problem.has("trace")).isFalse();
        assertThat(problem.has("errors")).isFalse();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class,
            LiquibaseAutoConfiguration.class})
    @Import({ApiSecurityConfiguration.class, BrowserSecurityConfiguration.class, DocumentationSecurityConfiguration.class,
            ApiSecurityErrorHandler.class, ApiProblemFactory.class})
    static class TestApplication {

        @Bean
        ServletRegistrationBean<HttpServlet> errorProbe() {
            return new ServletRegistrationBean<>(new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    response.sendError(Integer.parseInt(request.getParameter("status")), ERROR_DETAIL);
                }

                @Override
                protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    response.sendError(409, ERROR_DETAIL);
                }
            }, "/api/v1/products");
        }
    }
}
