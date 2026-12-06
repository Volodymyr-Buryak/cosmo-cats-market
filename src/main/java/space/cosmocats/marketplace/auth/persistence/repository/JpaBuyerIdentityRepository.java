package space.cosmocats.marketplace.auth.persistence.repository;

import java.util.UUID;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity.Provider;
import space.cosmocats.marketplace.auth.persistence.entity.BuyerIdentityEntity;

@Repository
public interface JpaBuyerIdentityRepository extends JpaRepository<BuyerIdentityEntity, UUID> {

    Optional<BuyerIdentityEntity> findByProviderAndIssuerAndSubject(Provider provider, String issuer, String subject);

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    <S extends BuyerIdentityEntity> S saveAndFlush(S entity);
}
