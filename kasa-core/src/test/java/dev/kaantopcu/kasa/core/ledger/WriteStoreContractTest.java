package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

abstract class WriteStoreContractTest {

    private static final Instant RECORDED_AT = Instant.parse("2026-12-14T09:00:00Z");
    private static final LocalDate VALUE_DATE = LocalDate.of(2026, 12, 14);
    private static final Account HELD = account("seller:42:held", Side.CREDIT, BalancePolicy.nonNegative());
    private static final Hold HOLD = holdOf("payout-1-hold");

    private WriteStore store;

    protected abstract WriteStore createStore();

    @BeforeEach
    void createStoreWithOpenAccounts() {
        store = createStore();
        store.open(CUSTOMER_PAYMENTS);
        store.open(SELLER_WALLET);
    }

    @Test
    void findsOpenedAccountWithItsStatusAndBalance() {
        append(moneyIn("order-1", "100.00").build());
        store.changeStatus(SELLER_WALLET.id(), AccountStatus.FROZEN);

        assertThat(store.findAccount(SELLER_WALLET.id()))
                .contains(state(SELLER_WALLET, AccountStatus.FROZEN, "100.00"));
    }

    @Test
    void findsNothingForAccountThatWasNeverOpened() {
        assertThat(store.findAccount(HELD.id())).isEmpty();
    }

    @Test
    void keepsStatusWhenAccountIsOpenedAgain() {
        store.changeStatus(SELLER_WALLET.id(), AccountStatus.FROZEN);

        store.open(SELLER_WALLET);

        assertThat(store.findAccount(SELLER_WALLET.id()))
                .contains(state(SELLER_WALLET, AccountStatus.FROZEN, "0.00"));
    }

    @Test
    void remembersThatAccountIsHeld() {
        store.open(HELD);

        store.markHeld(HELD.id());

        assertThat(store.findAccount(HELD.id())).contains(held(HELD, "0.00"));
    }

    @Test
    void loadsOnlyOpenedAccountsOfTransaction() {
        Transaction transaction = Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(HELD, lira("100.00"))
                .build();

        Posting posting = store.load(transaction);

        assertThat(posting.transaction()).isEqualTo(transaction);
        assertThat(posting.accounts()).containsOnlyKeys(CUSTOMER_PAYMENTS.id());
        assertThat(posting.stateOf(CUSTOMER_PAYMENTS)).isEqualTo(open(CUSTOMER_PAYMENTS, "0.00"));
    }

    @Test
    void loadsNoRefundLimitsWhenOriginalIsUnknown() {
        Posting posting = store.load(moneyOut("refund-1", "10.00").refundOf("order-1").build());

        assertThat(posting.refundLimits()).isEmpty();
    }

    @Test
    void loadsRefundLimitsFromWholeRefundChain() {
        append(moneyIn("order-1", "100.00").build());
        append(moneyOut("refund-1", "60.00").refundOf("order-1").build());
        append(moneyIn("refund-1-undone", "20.00").refundOf("refund-1").build());

        RefundLimits limits = store.load(moneyOut("refund-2", "10.00").refundOf("order-1").build())
                .refundLimits().orElseThrow();

        assertThatCode(() -> limits.requireRefundable(SELLER_WALLET, lira("-60.00"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> limits.requireRefundable(SELLER_WALLET, lira("-60.01")))
                .isInstanceOf(RefundExceedsOriginalException.class);
    }

    @Test
    void startsWithEmptyChainTip() {
        assertThat(store.chainTip()).isEqualTo(ChainTip.EMPTY);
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
        store.remember(HOLD);
        store.remember(otherHold);

        store.settle(HOLD);

        assertThat(store.activeHoldsFrom(SELLER_WALLET.id())).isEqualTo(1);
        assertThat(store.activeHoldsFrom(CUSTOMER_PAYMENTS.id())).isZero();
        assertThat(store.findHold(HOLD.key())).contains(new HoldState(HOLD, false));
        assertThat(store.findHold(otherHold.key())).contains(new HoldState(otherHold, true));
    }

    @Test
    void doesNotReactivateSettledHoldThatIsRememberedAgain() {
        store.remember(HOLD);
        store.settle(HOLD);

        store.remember(HOLD);

        assertThat(store.findHold(HOLD.key())).contains(new HoldState(HOLD, false));
        assertThat(store.activeHoldsFrom(SELLER_WALLET.id())).isZero();
    }

    private PostedTransaction append(Transaction transaction) {
        Hash previousHash = store.chainTip().hash();
        Hash hash = HashChain.hashOf(previousHash, HashChain.canonicalOf(transaction, RECORDED_AT, VALUE_DATE));
        PostedTransaction posted = new PostedTransaction(transaction, RECORDED_AT, VALUE_DATE, previousHash, hash);
        store.append(posted);
        return posted;
    }

    private static Hold holdOf(String key) {
        return new Hold(new IdempotencyKey(key), new HoldableAccount(SELLER_WALLET, HELD), lira("30.00"));
    }
}
