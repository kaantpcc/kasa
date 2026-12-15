package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.lira;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreLedgerTest {

    @Test
    void readsWhatAnotherLedgerWroteToSameStore() {
        LedgerStore store = new LockingLedgerStore();
        StoreLedger writer = new StoreLedger(store, TestClocks.FIXED);
        writer.open(CUSTOMER_PAYMENTS);
        writer.open(SELLER_WALLET);
        writer.post(moneyIn("order-1", "100.00").build());

        StoreLedger reader = new StoreLedger(store, TestClocks.FIXED);

        assertThat(reader.balance(SELLER_WALLET)).isEqualTo(lira("100.00"));
    }

    @Test
    void rejectsNullStore() {
        assertThatThrownBy(() -> new StoreLedger(null, TestClocks.FIXED))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("store");
    }

    @Test
    void rejectsNullClock() {
        assertThatThrownBy(() -> new StoreLedger(new LockingLedgerStore(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("clock");
    }
}
