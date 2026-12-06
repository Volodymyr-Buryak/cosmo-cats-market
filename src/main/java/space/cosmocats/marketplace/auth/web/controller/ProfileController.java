package space.cosmocats.marketplace.auth.web.controller;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.oauth2.core.user.OAuth2User;
import space.cosmocats.marketplace.auth.web.dto.ProfileResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

@RestController
@Profile("github & !no-auth")
public class ProfileController {

    @GetMapping("/profile")
    public ProfileResponse profile(@AuthenticationPrincipal OAuth2User user) {
        return ProfileResponse.builder()
                .id(user.getName())
                .login(user.getAttribute("login"))
                .build();
    }

}

