package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.BrokenRecord;
import dev.kaantopcu.kasa.core.ledger.BrokenRecord.Reason;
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

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(EmptyLedgerTables.class)
class TamperedLedgerTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Account PAYMENTS = Account.debitNormal("payments", TRY, BalancePolicy.unlimited());
    private static final Account WALLET = Account.creditNormal("seller:42:wallet", TRY, BalancePolicy.nonNegative());
    private static final long WALLET_OPENING = 2;
    private static final long FIRST_ORDER = 3;
    private static final long SECOND_ORDER = 4;
    private static final long THIRD_ORDER = 5;
    private static final long FREEZING = 6;

    private final Ledger ledger = new StoreLedger(EmptyLedgerTables.store(),
            Clock.fixed(Instant.parse("2026-12-22T10:00:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void recordThreeOrders() {
        ledger.open(PAYMENTS);
        ledger.open(WALLET);
        ledger.post(order("order-1"));
        ledger.post(order("order-2"));
        ledger.post(order("order-3"));
        ledger.freeze(WALLET);
    }

    @Test
    void findsNothingInUntouchedLedger() {
        assertThat(ledger.verifyChain()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesMadeByHand")
    void findsRecordChangedByHand(String change, String sql, BrokenRecord expected) throws SQLException {
        executeWithoutForeignKeys(sql);

        assertThat(ledger.verifyChain()).contains(expected);
    }

    private static Stream<Arguments> changesMadeByHand() {
        return Stream.of(
                Arguments.of("both amounts changed",
                        "UPDATE kasa.entries SET amount = 900 WHERE transaction_position = 4",
                        new BrokenRecord(SECOND_ORDER, Reason.HASH_MISMATCH)),
                Arguments.of("balance policy changed",
                        "UPDATE kasa.accounts SET balance_policy = 'unlimited' WHERE id = 'seller:42:wallet'",
                        new BrokenRecord(WALLET_OPENING, Reason.HASH_MISMATCH)),
                Arguments.of("whole transaction deleted", """
                        DELETE FROM kasa.entries WHERE transaction_position = 4;
                        DELETE FROM kasa.transactions WHERE position = 4;
                        DELETE FROM kasa.chain_records WHERE position = 4
                        """,
                        new BrokenRecord(SECOND_ORDER, Reason.HASH_MISMATCH)),
                Arguments.of("one amount changed",
                        "UPDATE kasa.entries SET amount = 900 WHERE transaction_position = 4 AND line = 1",
                        new BrokenRecord(SECOND_ORDER, Reason.UNREADABLE)),
                Arguments.of("entries deleted",
                        "DELETE FROM kasa.entries WHERE transaction_position = 4",
                        new BrokenRecord(SECOND_ORDER, Reason.UNREADABLE)),
                Arguments.of("transaction row deleted",
                        "DELETE FROM kasa.transactions WHERE position = 4",
                        new BrokenRecord(SECOND_ORDER, Reason.UNREADABLE)),
                Arguments.of("status change deleted",
                        "DELETE FROM kasa.account_status_changes",
                        new BrokenRecord(FREEZING, Reason.UNREADABLE)),
                Arguments.of("latest balance changed", """
                        UPDATE kasa.entries SET balance_after = 9999
                        WHERE transaction_position = 5 AND account_id = 'seller:42:wallet'
                        """,
                        new BrokenRecord(THIRD_ORDER, Reason.WRONG_BALANCE)),
                Arguments.of("first balance of a debit account changed",
                        "UPDATE kasa.entries SET balance_after = 1 WHERE transaction_position = 3 AND account_id = 'payments'",
                        new BrokenRecord(FIRST_ORDER, Reason.WRONG_BALANCE)),
                Arguments.of("balance changed together with every later one", """
                        UPDATE kasa.entries SET balance_after = balance_after + 500
                        WHERE transaction_position >= 4 AND account_id = 'seller:42:wallet'
                        """,
                        new BrokenRecord(SECOND_ORDER, Reason.WRONG_BALANCE)),
                Arguments.of("balance and a later description changed", """
                        UPDATE kasa.entries SET balance_after = 9999 WHERE transaction_position = 3;
                        UPDATE kasa.transactions SET description = 'Changed' WHERE position = 5
                        """,
                        new BrokenRecord(THIRD_ORDER, Reason.HASH_MISMATCH)));
    }

    private static Transaction order(String key) {
        return Transaction.builder(key)
                .debit(PAYMENTS, Money.of("100.00", TRY))
                .credit(WALLET, Money.of("100.00", TRY))
                .build();
    }

    private static void executeWithoutForeignKeys(String sql) throws SQLException {
        try (Connection connection = TestDatabase.migrated().getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("SET session_replication_role = replica");
            statement.execute(sql);
        }
    }
}
