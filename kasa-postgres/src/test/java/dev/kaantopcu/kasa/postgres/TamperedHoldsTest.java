package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.ledger.BrokenRecord;
import dev.kaantopcu.kasa.core.ledger.BrokenRecord.Reason;
import dev.kaantopcu.kasa.core.ledger.Hold;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.Ledger;
import dev.kaantopcu.kasa.core.ledger.StoreLedger;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(EmptyLedgerTables.class)
class TamperedHoldsTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Account PAYMENTS = Account.debitNormal("payments", TRY, BalancePolicy.unlimited());
    private static final Account WALLET = Account.creditNormal("seller:42:wallet", TRY, BalancePolicy.nonNegative());
    private static final Account HELD = Account.creditNormal("seller:42:held", TRY, BalancePolicy.nonNegative());
    private static final Account OTHER_HELD = Account.creditNormal("seller:42:payouts", TRY, BalancePolicy.nonNegative());
    private static final HoldableAccount SELLER = new HoldableAccount(WALLET, HELD);
    private static final long ORDER = 5;
    private static final long CAPTURED_HOLD = 6;
    private static final long ACTIVE_HOLD = 7;
    private static final long CAPTURE = 8;
    private static final long FIRST_AFTER_SETUP = 9;

    private final Ledger ledger = new StoreLedger(EmptyLedgerTables.store(),
            Clock.fixed(Instant.parse("2026-12-22T10:00:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void placeTwoHoldsAndCaptureOne() {
        ledger.open(PAYMENTS);
        ledger.openHoldable(SELLER);
        ledger.post(payment("order-1", PAYMENTS, WALLET));
        ledger.placeHold(hold("captured", SELLER));
        ledger.placeHold(hold("active", SELLER));
        ledger.captureHold(new IdempotencyKey("captured"), PAYMENTS, Money.of("20.00", TRY));
    }

    @Test
    void findsNothingInUntouchedHolds() {
        assertThat(ledger.verifyChain()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesMadeByHand")
    void findsHoldChangedByHand(String change, String sql, BrokenRecord expected) throws SQLException {
        TestDatabase.executeWithoutForeignKeys(sql);

        assertThat(ledger.verifyChain()).contains(expected);
    }

    private static Stream<Arguments> changesMadeByHand() {
        return Stream.of(
                Arguments.of("amount changed",
                        "UPDATE kasa.holds SET amount = 1 WHERE idempotency_key = 'active'",
                        new BrokenRecord(ACTIVE_HOLD, Reason.WRONG_HOLD)),
                Arguments.of("moved to another available account",
                        "UPDATE kasa.holds SET available_account_id = 'payments' WHERE idempotency_key = 'active'",
                        new BrokenRecord(ACTIVE_HOLD, Reason.WRONG_HOLD)),
                Arguments.of("moved to another held account",
                        "UPDATE kasa.holds SET held_account_id = 'payments' WHERE idempotency_key = 'active'",
                        new BrokenRecord(ACTIVE_HOLD, Reason.WRONG_HOLD)),
                Arguments.of("capture forgotten",
                        "DELETE FROM kasa.hold_settlements",
                        new BrokenRecord(CAPTURE, Reason.WRONG_HOLD)),
                Arguments.of("capture turned into a release",
                        "UPDATE kasa.hold_settlements SET settled_by = 'captured:release'",
                        new BrokenRecord(CAPTURE, Reason.WRONG_HOLD)),
                Arguments.of("active hold marked as released",
                        "INSERT INTO kasa.hold_settlements VALUES ('active', 'active:release')",
                        new BrokenRecord(ACTIVE_HOLD, Reason.WRONG_HOLD)),
                Arguments.of("active hold deleted",
                        "DELETE FROM kasa.holds WHERE idempotency_key = 'active'",
                        new BrokenRecord(ACTIVE_HOLD, Reason.WRONG_HOLD)),
                Arguments.of("payment turned into a hold",
                        "INSERT INTO kasa.holds VALUES ('order-1', 'payments', 'seller:42:wallet', 100)",
                        new BrokenRecord(ORDER, Reason.WRONG_HOLD)),
                Arguments.of("hold changed before a balance", """
                        UPDATE kasa.holds SET amount = 1 WHERE idempotency_key = 'captured';
                        UPDATE kasa.entries SET balance_after = 9999 WHERE transaction_position = 7
                        """,
                        new BrokenRecord(CAPTURED_HOLD, Reason.WRONG_HOLD)),
                Arguments.of("balance changed before a hold", """
                        UPDATE kasa.entries SET balance_after = 9999 WHERE transaction_position = 5;
                        UPDATE kasa.holds SET amount = 1 WHERE idempotency_key = 'active'
                        """,
                        new BrokenRecord(ORDER, Reason.WRONG_BALANCE)));
    }

    @Test
    void acceptsEntriesFromBeforeAccountBecameHeld() {
        ledger.open(OTHER_HELD);
        ledger.post(payment("order-2", PAYMENTS, OTHER_HELD));
        ledger.post(payment("order-2-undone", OTHER_HELD, PAYMENTS));
        ledger.openHoldable(new HoldableAccount(WALLET, OTHER_HELD));

        assertThat(ledger.verifyChain()).isEmpty();
    }

    @Test
    void acceptsAccountHeldRightAfterMoneyPassedThroughIt() {
        ledger.open(OTHER_HELD);
        ledger.post(Transaction.builder("passed-through")
                .debit(PAYMENTS, Money.of("100.00", TRY))
                .credit(OTHER_HELD, Money.of("100.00", TRY))
                .debit(OTHER_HELD, Money.of("100.00", TRY))
                .credit(PAYMENTS, Money.of("100.00", TRY))
                .build());
        ledger.openHoldable(new HoldableAccount(WALLET, OTHER_HELD));

        assertThat(ledger.verifyChain()).isEmpty();
    }

    @Test
    void findsDeletedHoldThatMadeItsAccountHeld() throws SQLException {
        ledger.open(OTHER_HELD);
        ledger.placeHold(hold("first", new HoldableAccount(WALLET, OTHER_HELD)));

        TestDatabase.executeWithoutForeignKeys("DELETE FROM kasa.holds WHERE idempotency_key = 'first'");

        assertThat(ledger.verifyChain()).contains(new BrokenRecord(FIRST_AFTER_SETUP + 1, Reason.WRONG_HOLD));
    }

    private static Transaction payment(String key, Account from, Account to) {
        return Transaction.builder(key)
                .debit(from, Money.of("100.00", TRY))
                .credit(to, Money.of("100.00", TRY))
                .build();
    }

    private static Hold hold(String key, HoldableAccount account) {
        return new Hold(new IdempotencyKey(key), account, Money.of("30.00", TRY));
    }
}
