package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static dev.kaantopcu.kasa.core.ledger.Hash.GENESIS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountOpenedTest {

    @Test
    void rejectsNullAccount() {
        assertThatThrownBy(() -> new AccountOpened(null, Instant.EPOCH, GENESIS, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("account");
    }

    @Test
    void rejectsNullRecordedAt() {
        assertThatThrownBy(() -> new AccountOpened(SELLER_WALLET, null, GENESIS, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("recordedAt");
    }

    @Test
    void rejectsNullPreviousHash() {
        assertThatThrownBy(() -> new AccountOpened(SELLER_WALLET, Instant.EPOCH, null, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("previousHash");
    }

    @Test
    void rejectsNullHash() {
        assertThatThrownBy(() -> new AccountOpened(SELLER_WALLET, Instant.EPOCH, GENESIS, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("hash");
    }
}
