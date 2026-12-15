package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountId;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static dev.kaantopcu.kasa.core.account.AccountStatus.FROZEN;
import static dev.kaantopcu.kasa.core.ledger.Hash.GENESIS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountStatusChangedTest {

    private static final AccountId WALLET_ID = SELLER_WALLET.id();

    @Test
    void rejectsNullAccountId() {
        assertThatThrownBy(() -> new AccountStatusChanged(null, FROZEN, Instant.EPOCH, GENESIS, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("accountId");
    }

    @Test
    void rejectsNullStatus() {
        assertThatThrownBy(() -> new AccountStatusChanged(WALLET_ID, null, Instant.EPOCH, GENESIS, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("status");
    }

    @Test
    void rejectsNullRecordedAt() {
        assertThatThrownBy(() -> new AccountStatusChanged(WALLET_ID, FROZEN, null, GENESIS, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("recordedAt");
    }

    @Test
    void rejectsNullPreviousHash() {
        assertThatThrownBy(() -> new AccountStatusChanged(WALLET_ID, FROZEN, Instant.EPOCH, null, GENESIS))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("previousHash");
    }

    @Test
    void rejectsNullHash() {
        assertThatThrownBy(() -> new AccountStatusChanged(WALLET_ID, FROZEN, Instant.EPOCH, GENESIS, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("hash");
    }
}
