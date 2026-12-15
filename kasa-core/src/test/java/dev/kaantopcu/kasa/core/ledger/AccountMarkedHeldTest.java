package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountId;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static dev.kaantopcu.kasa.core.ledger.Hash.GENESIS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountMarkedHeldTest {

    private static final AccountId WALLET_ID = SELLER_WALLET.id();

    @Test
    void rejectsNullAccountId() {
        assertThatThrownBy(() -> new AccountMarkedHeld(null, Instant.EPOCH, GENESIS, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("accountId");
    }

    @Test
    void rejectsNullRecordedAt() {
        assertThatThrownBy(() -> new AccountMarkedHeld(WALLET_ID, null, GENESIS, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("recordedAt");
    }

    @Test
    void rejectsNullPreviousHash() {
        assertThatThrownBy(() -> new AccountMarkedHeld(WALLET_ID, Instant.EPOCH, null, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("previousHash");
    }

    @Test
    void rejectsNullHash() {
        assertThatThrownBy(() -> new AccountMarkedHeld(WALLET_ID, Instant.EPOCH, GENESIS, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("hash");
    }
}
