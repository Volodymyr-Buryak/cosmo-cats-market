package space.cosmocats.marketplace.common.web.error.model;

import java.net.URI;
import java.util.List;
import org.springframework.http.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.MessageSource;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.context.request.WebRequest;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.bind.MethodArgumentNotValidException;
import space.cosmocats.marketplace.common.exception.ConflictException;
import space.cosmocats.marketplace.common.exception.NotFoundException;
import space.cosmocats.marketplace.common.exception.DomainRuleViolationException;

@Component
@RequiredArgsConstructor
public class ApiProblemFactory {
    private static final String BASE_ERROR_URI = "https://cosmo-cats.market/errors";

    private final MessageSource messageSource;

    public ApiProblem unauthorized(WebRequest request) {
        return securityProblem(HttpStatus.UNAUTHORIZED, "unauthorized",
                "A valid Bearer token is required to access this resource.", request);
    }

    public ApiProblem forbidden(WebRequest request) {
        return securityProblem(HttpStatus.FORBIDDEN, "forbidden",
                "You do not have permission to access this resource.", request);
    }

    public ApiProblem invalidAuthenticationRequest(WebRequest request) {
        return securityProblem(HttpStatus.BAD_REQUEST, "invalid-authentication-request",
                "The Bearer authentication request is invalid.", request);
    }

    private ApiProblem securityProblem(HttpStatus status, String code, String defaultDetail, WebRequest request) {
        return ApiProblem.builder()
                .status(status)
                .type(errorType(code))
                .title(messageSource.getMessage("error." + code + ".title", null,
                        status.getReasonPhrase(), request.getLocale()))
                .detail(messageSource.getMessage("error." + code + ".detail", null,
                        defaultDetail, request.getLocale()))
                .instance(resolveRequestInstance(request))
                .build();
    }

    public ApiProblem notFound(NotFoundException exception, WebRequest request) {
        return ApiProblem.builder()
                .status(HttpStatus.NOT_FOUND)
                .type(errorType("not-found"))
                .title(localize("error.not-found.title", "Not Found"))
                .detail(localize(
                        exception.getMessageKey(),
                        "Requested resource was not found.", exception.getArgs()
                ))
                .instance(resolveRequestInstance(request))
                .build();
    }

    public ApiProblem domainRuleViolation(DomainRuleViolationException exception, WebRequest request) {
        return ApiProblem.builder()
                .status(HttpStatus.UNPROCESSABLE_CONTENT)
                .type(errorType("domain-rule-violation"))
                .title(localize("error.domain-rule-violation.title", "Domain rule violation"))
                .detail(localize(
                        exception.getMessageKey(),
                        "The operation could not be completed because it violates a domain rule.",
                        exception.getArgs()
                ))
                .instance(resolveRequestInstance(request))
                .build();
    }

    public ApiProblem conflict(ConflictException exception, WebRequest request) {
        return ApiProblem.builder()
                .status(HttpStatus.CONFLICT)
                .type(errorType("conflict"))
                .title(localize("error.conflict.title", "Conflict"))
                .detail(localize(
                        exception.getMessageKey(),
                        "The operation conflicts with the current state of the resource.",
                        exception.getArgs()
                ))
                .instance(resolveRequestInstance(request))
                .build();
    }

    public ApiProblem internalServerError(WebRequest request) {
        return ApiProblem.builder()
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .type(errorType("internal-server-error"))
                .title(localize("error.internal-server-error.title", "Internal Server Error"))
                .detail(localize(
                        "error.internal-server-error.detail",
                        "An unexpected error occurred."
                ))
                .instance(resolveRequestInstance(request))
                .build();
    }

    public ApiProblem validationError(MethodArgumentNotValidException exception, WebRequest request) {
        ProblemDetail problemDetail = exception.updateAndGetBody(messageSource, LocaleContextHolder.getLocale());
        problemDetail.setType(errorType("validation-error"));

        if (problemDetail.getInstance() == null) {
            problemDetail.setInstance(resolveRequestInstance(request));
        }

        List<ApiError> errors = exception.getBindingResult()
                .getAllErrors()
                .stream()
                .map(this::toApiError)
                .toList();

        return new ApiProblem(problemDetail, errors);
    }

    private ApiError toApiError(ObjectError error) {
        String pointer = (error instanceof FieldError fieldError)
                ? toJsonPointer(fieldError.getField())
                : null;

        return new ApiError(
                localize(error),
                pointer
        );
    }

    private static String toJsonPointer(String field) {
        return "/" + field
                .replace(".", "/")
                .replaceAll("\\[(\\d+)\\]", "/$1");
    }

    private static URI errorType(String type) {
        return URI.create(BASE_ERROR_URI + "/" + type);
    }

    private static URI resolveRequestInstance(WebRequest request) {
        if (request instanceof ServletWebRequest servletRequest) {
            return URI.create(servletRequest.getRequest().getRequestURI());
        }
        return null;
    }

    private String localize(ObjectError error) {
        return messageSource.getMessage(error, LocaleContextHolder.getLocale());
    }

    private String localize(String messageKey, String defaultMessage, Object... arguments) {
        return messageSource.getMessage(messageKey, arguments, defaultMessage, LocaleContextHolder.getLocale());
    }

}
