package space.cosmocats.marketplace.auth.domain.model;

public record BuyerIdentity(
        Provider provider,
        String issuer,
        String subject
) {
    public enum Provider {
        GITHUB, JWT
    }
}
