package space.cosmocats.marketplace.auth.persistence.entity;

import lombok.*;
import java.util.UUID;
import jakarta.persistence.*;
import space.cosmocats.marketplace.common.persistence.BaseEntity;
import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity.Provider;

@Entity
@Table(name = "buyer_identities", schema = "public")
@AttributeOverride(name = "id", column = @Column(name = "buyer_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BuyerIdentityEntity extends BaseEntity {

    @Enumerated(EnumType.STRING)
    private Provider provider;

    private String issuer;

    private String subject;

    @Builder
    public BuyerIdentityEntity(UUID id, Provider provider, String issuer, String subject) {
        super(id);
        this.provider = provider;
        this.issuer = issuer;
        this.subject = subject;
    }

}
