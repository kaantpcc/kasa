package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.Hold;
import dev.kaantopcu.kasa.core.ledger.HoldState;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.SQLException;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresWriteStoreHoldsTest extends WriteStoreTestCase {

    private static final Account WALLET = Account.creditNormal("seller:42:wallet", TRY, BalancePolicy.nonNegative());
    private static final Account HELD = Account.creditNormal("seller:42:held", TRY, BalancePolicy.nonNegative());
    private static final Account CASH = Account.debitNormal("cash", TRY, BalancePolicy.unlimited());
    private static final Money AMOUNT = Money.of("30.00", TRY);

    private long position;

    @BeforeEach
    void openAccounts() {
        store.open(opening(WALLET, 1));
        store.open(opening(HELD, 2));
        store.open(opening(CASH, 3));
        store.markHeld(new AccountMarkedHeld(HELD.id(), RECORDED_AT, hash(3), hash(4)));
        position = 4;
    }

    @Test
    void findsNothingForHoldThatWasNotPlaced() {
        assertThat(store.findHold(new IdempotencyKey("payout-1"))).isEmpty();
    }

    @Test
    void remembersPlacedHoldAsActive() {
        Hold hold = place("payout-1");

        assertThat(store.findHold(hold.key())).contains(new HoldState(hold, true));
    }

    @ParameterizedTest
    @ValueSource(strings = {":capture", ":release"})
    void settlesHoldByItsCaptureOrRelease(String suffix) {
        Hold hold = place("payout-1");
        append(fromHeld("payout-1" + suffix));

        store.settle(hold);

        assertThat(store.findHold(hold.key())).contains(new HoldState(hold, false));
    }

    @Test
    void countsOnlyActiveHoldsFromAccount() {
        Hold settled = place("payout-1");
        place("payout-2");
        append(fromHeld("payout-1:release"));
        store.settle(settled);

        assertThat(store.activeHoldsFrom(WALLET.id())).isEqualTo(1);
        assertThat(store.activeHoldsFrom(CASH.id())).isZero();
    }

    @Test
    void keepsSettledHoldSettledWhenRememberedAgain() {
        Hold hold = place("payout-1");
        append(fromHeld("payout-1:release"));
        store.settle(hold);

        store.remember(hold);

        assertThat(store.findHold(hold.key())).contains(new HoldState(hold, false));
        assertThat(store.activeHoldsFrom(WALLET.id())).isZero();
    }

    @Test
    void refusesToSettleHoldWithoutCaptureOrRelease() {
        Hold hold = place("payout-1");
        append(fromHeld("payout-1:refund"));

        assertThatThrownBy(() -> store.settle(hold))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Hold payout-1 has no capture or release to settle it");
    }

    @Test
    void refusesToRememberHoldBeforeItsTransaction() {
        Hold hold = holdOf("payout-1");

        assertThatThrownBy(() -> store.remember(hold))
                .isInstanceOf(PostgresStoreException.class)
                .cause()
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("23503"));
    }

    private Hold place(String key) {
        Hold hold = holdOf(key);
        append(Transaction.builder(key).debit(WALLET, AMOUNT).credit(HELD, AMOUNT).build());
        store.remember(hold);
        return hold;
    }

    private static Hold holdOf(String key) {
        return new Hold(new IdempotencyKey(key), new HoldableAccount(WALLET, HELD), AMOUNT);
    }

    private static Transaction fromHeld(String key) {
        return Transaction.builder(key).debit(HELD, AMOUNT).credit(WALLET, AMOUNT).build();
    }

    private void append(Transaction transaction) {
        position++;
        store.append(new PostedTransaction(transaction, RECORDED_AT, LocalDate.of(2026, 12, 18),
                hash(position - 1), hash(position)));
    }
}
