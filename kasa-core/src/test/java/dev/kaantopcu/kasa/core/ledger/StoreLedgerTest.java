package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.lira;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreLedgerTest {

    private static final Account HELD = PostingFixture.account("seller:42:held", Side.CREDIT, BalancePolicy.nonNegative());
    private static final HoldableAccount SELLER = new HoldableAccount(SELLER_WALLET, HELD);
    private static final Instant TEN = Instant.parse("2026-12-15T10:00:00Z");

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
    void recordsEveryAccountChangeInChain() {
        LedgerStore store = new LockingLedgerStore();
        StoreLedger ledger = new StoreLedger(store, TestClocks.FIXED);

        ledger.openHoldable(SELLER);
        ledger.freeze(SELLER_WALLET);
        ledger.unfreeze(SELLER_WALLET);
        ledger.close(SELLER_WALLET);

        assertThat(chainOf(store)).extracting(StoreLedgerTest::describe).containsExactly(
                "opened seller:42:wallet", "opened seller:42:held", "marked held seller:42:held",
                "FROZEN seller:42:wallet", "OPEN seller:42:wallet", "CLOSED seller:42:wallet");
    }

    @Test
    void startsChainFromGenesisWithFirstOpening() {
        LedgerStore store = new LockingLedgerStore();
        StoreLedger ledger = new StoreLedger(store, TestClocks.FIXED);

        ledger.open(SELLER_WALLET);

        assertThat(chainOf(store).getFirst().previousHash()).isEqualTo(Hash.GENESIS);
    }

    @Test
    void recordsNothingWhenAccountChangeChangesNothing() {
        LedgerStore store = new LockingLedgerStore();
        StoreLedger ledger = new StoreLedger(store, TestClocks.FIXED);
        ledger.openHoldable(SELLER);
        ledger.freeze(SELLER_WALLET);

        ledger.open(SELLER_WALLET);
        ledger.openHoldable(SELLER);
        ledger.freeze(SELLER_WALLET);

        assertThat(chainOf(store)).extracting(StoreLedgerTest::describe).containsExactly(
                "opened seller:42:wallet", "opened seller:42:held", "marked held seller:42:held",
                "FROZEN seller:42:wallet");
    }

    @Test
    void linksAccountChangesAndTransactionsInOneChain() {
        LedgerStore store = new LockingLedgerStore();
        StoreLedger ledger = new StoreLedger(store, TestClocks.FIXED);
        ledger.open(CUSTOMER_PAYMENTS);
        ledger.open(SELLER_WALLET);

        ledger.post(moneyIn("order-1", "100.00").build());
        ledger.freeze(SELLER_WALLET);

        assertThat(chainOf(store)).extracting(StoreLedgerTest::describe).containsExactly(
                "opened customer-payments", "opened seller:42:wallet", "posted order-1", "FROZEN seller:42:wallet");
        assertThat(ledger.verifyChain()).isEmpty();
    }

    @Test
    void stampsAccountChangesWithClockTimeThatNeverGoesBackwards() {
        LedgerStore store = new LockingLedgerStore();
        AdjustableClock clock = new AdjustableClock(TEN, ZoneOffset.UTC);
        StoreLedger ledger = new StoreLedger(store, clock);
        ledger.open(SELLER_WALLET);

        clock.advance(Duration.ofHours(-1));
        ledger.freeze(SELLER_WALLET);

        assertThat(chainOf(store)).extracting(ChainRecord::recordedAt).containsExactly(TEN, TEN);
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

    private static List<ChainRecord> chainOf(LedgerStore store) {
        return store.read(data -> {
            List<ChainRecord> records = new ArrayList<>();
            data.chain().forEach(records::add);
            return records;
        });
    }

    private static String describe(ChainRecord chainRecord) {
        return switch (chainRecord) {
            case PostedTransaction posted -> "posted " + posted.transaction().idempotencyKey().value();
            case AccountOpened opened -> "opened " + opened.account().id().value();
            case AccountStatusChanged changed -> changed.status() + " " + changed.accountId().value();
            case AccountMarkedHeld marked -> "marked held " + marked.accountId().value();
        };
    }
}
