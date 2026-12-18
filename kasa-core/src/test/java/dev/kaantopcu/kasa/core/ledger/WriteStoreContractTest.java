package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.account;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.held;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.lira;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyOut;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.state;
import static org.assertj.core.api.Assertions.assertThat;

abstract class WriteStoreContractTest {

    private static final Instant RECORDED_AT = Instant.parse("2026-12-14T09:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-14T10:00:00Z");
    private static final Account HELD = account("seller:42:held", Side.CREDIT, BalancePolicy.nonNegative());
    private static final Hold HOLD = holdOf("payout-1-hold");

    private WriteStore store;

    protected abstract WriteStore createStore();

    @BeforeEach
    void createStoreWithOpenAccounts() {
        store = createStore();
        PostingFixture.openAccount(store, CUSTOMER_PAYMENTS, RECORDED_AT);
        PostingFixture.openAccount(store, SELLER_WALLET, RECORDED_AT);
    }

    @Test
    void findsOpenedAccountWithItsStatusAndBalance() {
        append(moneyIn("order-1", "100.00").build());
        PostingFixture.changeStatus(store, SELLER_WALLET.id(), AccountStatus.FROZEN, RECORDED_AT);

        assertThat(store.findAccount(SELLER_WALLET.id()))
                .contains(state(SELLER_WALLET, AccountStatus.FROZEN, "100.00"));
    }

    @Test
    void findsNothingForAccountThatWasNeverOpened() {
        assertThat(store.findAccount(HELD.id())).isEmpty();
    }

    @Test
    void remembersThatAccountIsHeld() {
        PostingFixture.openAccount(store, HELD, RECORDED_AT);

        PostingFixture.markHeld(store, HELD.id(), RECORDED_AT);

        assertThat(store.findAccount(HELD.id())).contains(held(HELD, "0.00"));
    }

    @Test
    void findsOnlyOpenedAccountsOfTransaction() {
        Transaction transaction = Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(HELD, lira("100.00"))
                .build();

        assertThat(store.accountsOf(transaction))
                .containsOnly(Map.entry(CUSTOMER_PAYMENTS.id(), open(CUSTOMER_PAYMENTS, "0.00")));
    }

    @Test
    void findsNoRefundChainWhenOriginalIsUnknown() {
        assertThat(store.refundChainOf(new IdempotencyKey("order-1"))).isEmpty();
    }

    @Test
    void findsEmptyRefundChainWhenOriginalHasNoRefunds() {
        Transaction order = moneyIn("order-1", "100.00").build();
        append(order);

        assertThat(store.refundChainOf(order.idempotencyKey())).contains(new RefundChain(order, List.of()));
    }

    @Test
    void findsRefundsOfRefundsInRefundChain() {
        Transaction order = moneyIn("order-1", "100.00").build();
        Transaction refund = moneyOut("refund-1", "60.00").refundOf("order-1").build();
        Transaction refundUndone = moneyIn("refund-1-undone", "20.00").refundOf("refund-1").build();
        append(order);
        append(refund);
        append(refundUndone);
        append(moneyIn("order-2", "50.00").build());

        RefundChain chain = store.refundChainOf(order.idempotencyKey()).orElseThrow();

        assertThat(chain.original()).isEqualTo(order);
        assertThat(chain.refunds()).containsExactlyInAnyOrder(refund, refundUndone);
    }

    @Test
    void startsWithEmptyChainTip() {
        assertThat(createStore().chainTip()).isEqualTo(ChainTip.EMPTY);
    }

    @Test
    void movesChainTipToLatestOpening() {
        AccountOpened opened = PostingFixture.openAccount(store, HELD, LATER);

        assertThat(store.chainTip()).isEqualTo(new ChainTip(opened.hash(), LATER));
    }

    @Test
    void movesChainTipToLatestStatusChange() {
        AccountStatusChanged change = PostingFixture.changeStatus(store, SELLER_WALLET.id(), AccountStatus.FROZEN, LATER);

        assertThat(store.chainTip()).isEqualTo(new ChainTip(change.hash(), LATER));
    }

    @Test
    void movesChainTipToLatestMarkingHeld() {
        PostingFixture.openAccount(store, HELD, RECORDED_AT);

        AccountMarkedHeld marked = PostingFixture.markHeld(store, HELD.id(), LATER);

        assertThat(store.chainTip()).isEqualTo(new ChainTip(marked.hash(), LATER));
    }

    @Test
    void movesChainTipToLatestTransaction() {
        append(moneyIn("order-1", "100.00").build());
        PostedTransaction latest = append(moneyIn("order-2", "50.00").build());

        assertThat(store.chainTip()).isEqualTo(new ChainTip(latest.hash(), latest.recordedAt()));
        assertThat(store.findPosted(new IdempotencyKey("order-2"))).contains(latest);
        assertThat(store.findPosted(new IdempotencyKey("order-3"))).isEmpty();
    }

    @Test
    void countsOnlyActiveHoldsOfAccount() {
        Hold otherHold = holdOf("payout-2-hold");
        openHeldAccount();
        place(HOLD);
        place(otherHold);

        release(HOLD);

        assertThat(store.activeHoldsFrom(SELLER_WALLET.id())).isEqualTo(1);
        assertThat(store.activeHoldsFrom(CUSTOMER_PAYMENTS.id())).isZero();
        assertThat(store.findHold(HOLD.key())).contains(new HoldState(HOLD, false));
        assertThat(store.findHold(otherHold.key())).contains(new HoldState(otherHold, true));
    }

    @Test
    void doesNotReactivateSettledHoldThatIsRememberedAgain() {
        openHeldAccount();
        place(HOLD);
        release(HOLD);

        store.remember(HOLD);

        assertThat(store.findHold(HOLD.key())).contains(new HoldState(HOLD, false));
        assertThat(store.activeHoldsFrom(SELLER_WALLET.id())).isZero();
    }

    private PostedTransaction append(Transaction transaction) {
        return PostingFixture.append(store, transaction, RECORDED_AT);
    }

    private void openHeldAccount() {
        PostingFixture.openAccount(store, HELD, RECORDED_AT);
        PostingFixture.markHeld(store, HELD.id(), RECORDED_AT);
    }

    private void place(Hold hold) {
        append(hold.place());
        store.remember(hold);
    }

    private void release(Hold hold) {
        append(hold.release());
        store.settle(hold);
    }

    private static Hold holdOf(String key) {
        return new Hold(new IdempotencyKey(key), new HoldableAccount(SELLER_WALLET, HELD), lira("30.00"));
    }
}
