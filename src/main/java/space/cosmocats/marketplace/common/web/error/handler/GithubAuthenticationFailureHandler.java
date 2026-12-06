package space.cosmocats.marketplace.common.web.error.handler;

import java.io.IOException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;

public class GithubAuthenticationFailureHandler implements AuthenticationFailureHandler {

    private final AuthenticationFailureHandler safeFailureHandler = new SimpleUrlAuthenticationFailureHandler("/login?error");

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException, ServletException {

        String message = (isUserCancellation(exception))
                ? "GitHub sign-in was cancelled. You can try again."
                : "Unable to sign in with GitHub. Please try again.";

        safeFailureHandler.onAuthenticationFailure(request, response, new InsufficientAuthenticationException(message));
    }

    private static boolean isUserCancellation(AuthenticationException exception) {
        return (exception instanceof OAuth2AuthenticationException oauthException)
                && "access_denied".equals(oauthException.getError().getErrorCode());
    }
}
