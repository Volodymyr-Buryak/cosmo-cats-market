package space.cosmocats.marketplace.common.web.error.handler;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import space.cosmocats.marketplace.common.web.error.model.ApiProblem;
import space.cosmocats.marketplace.common.web.error.model.ApiProblemFactory;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.oauth2.server.resource.BearerTokenErrors;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.BearerTokenErrorCodes;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;

@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiSecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper objectMapper;
    private final ApiProblemFactory problemFactory;

    private final BearerTokenAccessDeniedHandler bearerAccessDeniedHandler = new BearerTokenAccessDeniedHandler();
    private final BearerTokenAuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();

    @Override
    @ExceptionHandler(AuthenticationException.class)
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException {
        var webRequest = new ServletWebRequest(request, response);
        if (exception instanceof AuthenticationServiceException) {
            log.error(
                    "Authentication service failed, requestPath={}, failureType={}",
                    request.getRequestURI(), exception.getClass().getSimpleName()
            );

            response.setStatus(HttpStatus.INTERNAL_SERVER_ERROR.value());
            writeProblem(response, problemFactory.internalServerError(webRequest));

            return;
        }

        bearerEntryPoint.commence(request, response, sanitizedAuthenticationException(exception));
        ApiProblem problem = (response.getStatus() == HttpStatus.BAD_REQUEST.value())
                ? problemFactory.invalidAuthenticationRequest(webRequest)
                : problemFactory.unauthorized(webRequest);

        writeProblem(response, problem);
    }

    @Override
    @ExceptionHandler(AccessDeniedException.class)
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException exception
    ) throws IOException {
        bearerAccessDeniedHandler.handle(request, response, exception);
        writeProblem(response, problemFactory.forbidden(new ServletWebRequest(request, response)));
    }

    private static AuthenticationException sanitizedAuthenticationException(AuthenticationException exception) {
        if (exception instanceof OAuth2AuthenticationException oauthException) {
            BearerTokenError error = (BearerTokenErrorCodes.INVALID_REQUEST.equals(oauthException.getError().getErrorCode()))
                    ? BearerTokenErrors.invalidRequest("The Bearer authentication request is invalid.")
                    : BearerTokenErrors.invalidToken("The access token is invalid.");

            return new OAuth2AuthenticationException(error);
        }

        return new InsufficientAuthenticationException("Authentication is required.");
    }

    private void writeProblem(HttpServletResponse response, ApiProblem problem) throws IOException {
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(objectMapper.writeValueAsBytes(problem));
    }

}
