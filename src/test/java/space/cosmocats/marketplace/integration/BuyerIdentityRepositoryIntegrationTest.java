package space.cosmocats.marketplace.integration;

import java.util.UUID;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

import space.cosmocats.marketplace.auth.domain.model.BuyerIdentity;
import space.cosmocats.marketplace.auth.domain.repository.BuyerIdentityRepository;
import space.cosmocats.marketplace.auth.persistence.repository.BuyerIdentityRepositoryAdapter;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(BuyerIdentityRepositoryAdapter.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BuyerIdentityRepositoryIntegrationTest extends PostgreSqlIntegrationTest {

    @Autowired
    private BuyerIdentityRepository buyerIdentityRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("Preserves buyer identity across transactions without merging different accounts")
    void shouldPreserveIdentityAcrossTransactionsWithoutMergingAccounts() {
        String subject = UUID.randomUUID().toString();
        var jwt = new BuyerIdentity(BuyerIdentity.Provider.JWT, "https://github.com", subject);
        try {
            UUID buyer = buyerIdentityRepository.getOrCreateBuyerId(jwt);
            assertThat(buyerIdentityRepository.getOrCreateBuyerId(jwt)).isEqualTo(buyer);
            assertThat(buyerIdentityRepository.getOrCreateBuyerId(new BuyerIdentity(BuyerIdentity.Provider.GITHUB,
                    "https://github.com", subject))).isNotEqualTo(buyer);
            assertThat(buyerIdentityRepository.getOrCreateBuyerId(new BuyerIdentity(BuyerIdentity.Provider.JWT,
                    "https://other.example", subject))).isNotEqualTo(buyer);
            assertThat(buyerIdentityRepository.getOrCreateBuyerId(new BuyerIdentity(BuyerIdentity.Provider.JWT,
                    "https://github.com", subject + "other"))).isNotEqualTo(buyer);
        } finally {
            jdbcTemplate.update("DELETE FROM buyer_identities WHERE subject IN (?, ?)", subject, subject + "other");
        }
    }

    @Test
    @DisplayName("Resolves one persistent buyer ID for concurrent first requests")
    void shouldResolveOneBuyerIdForConcurrentRequests() throws Exception {
        var identity = new BuyerIdentity(BuyerIdentity.Provider.JWT, "https://issuer.example",
                UUID.randomUUID().toString());
        try (var executor = Executors.newFixedThreadPool(8)) {
            var requests = new ArrayList<Callable<UUID>>();
            var transaction = new TransactionTemplate(transactionManager);
            for (int i = 0; i < 16; i++) {
                requests.add(() -> transaction.execute(status -> {
                    UUID buyerId = buyerIdentityRepository.getOrCreateBuyerId(identity);
                    assertThat(jdbcTemplate.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
                    return buyerId;
                }));
            }
            var results = executor.invokeAll(requests);
            UUID winner = results.getFirst().get();
            for (var result : results) {
                assertThat(result.get()).isEqualTo(winner);
            }
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM buyer_identities WHERE subject = ?",
                    Long.class, identity.subject())).isEqualTo(1L);
            assertThat(buyerIdentityRepository.getOrCreateBuyerId(identity)).isEqualTo(winner);
        } finally {
            jdbcTemplate.update("DELETE FROM buyer_identities WHERE subject = ?", identity.subject());
        }
    }

}
