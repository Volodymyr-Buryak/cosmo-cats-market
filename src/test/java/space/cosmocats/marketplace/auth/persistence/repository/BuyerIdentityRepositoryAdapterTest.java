package space.cosmocats.marketplace.auth.persistence.repository;

import java.util.UUID;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.dao.DataIntegrityViolationException;

import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity;
import space.cosmocats.marketplace.auth.persistence.entity.BuyerIdentityEntity;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class BuyerIdentityRepositoryAdapterTest {

    private static final BuyerIdentity IDENTITY = new BuyerIdentity(BuyerIdentity.Provider.JWT, "https://issuer.example", "cat");
    @Mock
    private JpaBuyerIdentityRepository jpaBuyerIdentityRepository;

    @InjectMocks
    private BuyerIdentityRepositoryAdapter buyerIdentityRepositoryAdapter;

    @Test
    @DisplayName("Returns an existing buyer ID without saving another identity")
    void shouldReturnExistingBuyerIdWithoutSaving() {
        BuyerIdentityEntity existingIdentity = entity(UUID.randomUUID());
        when(jpaBuyerIdentityRepository.findByProviderAndIssuerAndSubject(
                IDENTITY.provider(), IDENTITY.issuer(), IDENTITY.subject()))
                .thenReturn(Optional.of(existingIdentity));

        UUID actualBuyerId = buyerIdentityRepositoryAdapter.getOrCreateBuyerId(IDENTITY);

        assertThat(actualBuyerId).isEqualTo(existingIdentity.getId());
        verify(jpaBuyerIdentityRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Creates a server-generated buyer ID with the exact identity fields")
    void shouldCreateBuyerIdForNewIdentity() {
        ArgumentCaptor<BuyerIdentityEntity> identityCaptor = ArgumentCaptor.forClass(BuyerIdentityEntity.class);
        when(jpaBuyerIdentityRepository.findByProviderAndIssuerAndSubject(
                IDENTITY.provider(), IDENTITY.issuer(), IDENTITY.subject()))
                .thenReturn(Optional.empty());
        when(jpaBuyerIdentityRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        UUID actualBuyerId = buyerIdentityRepositoryAdapter.getOrCreateBuyerId(IDENTITY);

        verify(jpaBuyerIdentityRepository).saveAndFlush(identityCaptor.capture());
        BuyerIdentityEntity savedIdentity = identityCaptor.getValue();
        assertThat(actualBuyerId).isNotNull().isEqualTo(savedIdentity.getId());
        assertThat(savedIdentity.getId()).isNotNull();
        assertThat(savedIdentity.getProvider()).isEqualTo(IDENTITY.provider());
        assertThat(savedIdentity.getIssuer()).isEqualTo(IDENTITY.issuer());
        assertThat(savedIdentity.getSubject()).isEqualTo(IDENTITY.subject());
    }

    @Test
    @DisplayName("Returns the winner's buyer ID after a concurrent registration conflict")
    void shouldReturnWinnerBuyerIdAfterConcurrentRegistration() {
        BuyerIdentityEntity registeredIdentity = entity(UUID.randomUUID());
        when(jpaBuyerIdentityRepository.findByProviderAndIssuerAndSubject(
                IDENTITY.provider(), IDENTITY.issuer(), IDENTITY.subject()))
                .thenReturn(Optional.empty()).thenReturn(Optional.of(registeredIdentity));
        when(jpaBuyerIdentityRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("Concurrent registration"));

        UUID actualBuyerId = buyerIdentityRepositoryAdapter.getOrCreateBuyerId(IDENTITY);

        assertThat(actualBuyerId).isEqualTo(registeredIdentity.getId());
    }

    @Test
    @DisplayName("Propagates an integrity failure without a matching persisted identity")
    void shouldPropagateUnrelatedIntegrityFailure() {
        when(jpaBuyerIdentityRepository.findByProviderAndIssuerAndSubject(
                IDENTITY.provider(), IDENTITY.issuer(), IDENTITY.subject()))
                .thenReturn(Optional.empty());
        DataIntegrityViolationException failure = new DataIntegrityViolationException("Other constraint");
        when(jpaBuyerIdentityRepository.saveAndFlush(any())).thenThrow(failure);

        assertThatThrownBy(() -> buyerIdentityRepositoryAdapter.getOrCreateBuyerId(IDENTITY)).isSameAs(failure);
    }

    private static BuyerIdentityEntity entity(UUID id) {
        return BuyerIdentityEntity.builder()
                .id(id)
                .provider(IDENTITY.provider())
                .issuer(IDENTITY.issuer())
                .subject(IDENTITY.subject())
                .build();
    }
}
