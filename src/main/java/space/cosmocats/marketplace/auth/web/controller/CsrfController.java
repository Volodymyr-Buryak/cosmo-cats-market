package space.cosmocats.marketplace.auth.web.controller;

import org.springframework.context.annotation.Profile;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import space.cosmocats.marketplace.auth.web.dto.CsrfResponse;

@RestController
@Profile("github & !no-auth")
public class CsrfController {

    @GetMapping("/csrf")
    public CsrfResponse csrf(CsrfToken token) {
        return CsrfResponse.builder()
                .token(token.getToken())
                .headerName(token.getHeaderName())
                .parameterName(token.getParameterName())
                .build();
    }

}
