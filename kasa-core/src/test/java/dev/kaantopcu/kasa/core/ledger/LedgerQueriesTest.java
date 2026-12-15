package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static org.assertj.core.api.Assertions.assertThat;

class LedgerQueriesTest {

    private static final Instant RECORDED_AT = Instant.parse("2026-12-14T09:00:00Z");
    private static final LocalDate VALUE_DATE = LocalDate.of(2026, 12, 14);

    @Test
    void reportsFirstStoredTransactionWhoseHashDoesNotMatch() {
        InMemoryStore store = new InMemoryStore();
        PostedTransaction intact = PostingFixture.append(store, moneyIn("order-1", "100.00").build(), RECORDED_AT);
        PostedTransaction tampered = new PostedTransaction(moneyIn("order-2", "50.00").build(), RECORDED_AT, VALUE_DATE,
                intact.hash(), Hash.GENESIS);
        store.append(tampered);

        assertThat(new LedgerQueries(store).verifyChain()).contains(tampered);
    }
}
