package space.cosmocats.marketplace.auth.persistence.repository;

import java.util.UUID;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity;
import space.cosmocats.marketplace.auth.persistence.entity.BuyerIdentityEntity;
import space.cosmocats.marketplace.auth.domain.repository.BuyerIdentityRepository;

@Repository
@Profile("!no-auth")
@RequiredArgsConstructor
public class BuyerIdentityRepositoryAdapter implements BuyerIdentityRepository {

    private final JpaBuyerIdentityRepository jpaRepository;

    @Override
    public UUID getOrCreateBuyerId(BuyerIdentity identity) {
        return findBuyerId(identity).orElseGet(() -> create(identity));
    }

    private UUID create(BuyerIdentity identity) {
        var entity = BuyerIdentityEntity.builder()
                .id(UUID.randomUUID())
                .provider(identity.provider())
                .issuer(identity.issuer())
                .subject(identity.subject())
                .build();
        try {
            return jpaRepository.saveAndFlush(entity).getId();
        } catch (DataIntegrityViolationException exception) {
            return findBuyerId(identity)
                    .orElseThrow(() -> exception);
        }
    }

    private Optional<UUID> findBuyerId(BuyerIdentity identity) {
        return jpaRepository.findByProviderAndIssuerAndSubject(identity.provider(), identity.issuer(), identity.subject())
                .map(BuyerIdentityEntity::getId);
    }
}
