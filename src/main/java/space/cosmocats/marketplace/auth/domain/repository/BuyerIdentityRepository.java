package space.cosmocats.marketplace.auth.domain.repository;

import java.util.UUID;
import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity;

public interface BuyerIdentityRepository {
    UUID getOrCreateBuyerId(BuyerIdentity identity);
}
