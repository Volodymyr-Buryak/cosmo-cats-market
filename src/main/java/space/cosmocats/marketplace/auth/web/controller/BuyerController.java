package space.cosmocats.marketplace.auth.web.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import space.cosmocats.marketplace.auth.web.dto.BuyerResponse;
import space.cosmocats.marketplace.auth.application.CurrentBuyerService;

@RestController
@Profile("!no-auth")
@RequiredArgsConstructor
public class BuyerController {

    private final CurrentBuyerService currentBuyer;

    @GetMapping("/api/v1/buyers/me")
    public ResponseEntity<BuyerResponse> currentBuyer() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new BuyerResponse(currentBuyer.requireBuyerId()));
    }

}
