package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static dev.kaantopcu.kasa.postgres.SchemaFixture.CHECK_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.FOREIGN_KEY_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.UNIQUE_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.assertRejected;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.count;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.execute;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.inRolledBackTransaction;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.insertChainRecord;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.openAccount;
import static org.assertj.core.api.Assertions.assertThat;

class TransactionTablesTest {

    private static final String TRANSACTION = "transaction";
    private static final String WALLET = "seller:42:wallet";
    private static final String FEES = "fees";
    private static final String ORDER = "order-1";
    private static final LocalDate VALUE_DATE = LocalDate.parse("2026-12-15");
    private static final BigDecimal AMOUNT = new BigDecimal("100.10");

    private static final String INSERT_TRANSACTION = "INSERT INTO kasa.transactions "
            + "(position, idempotency_key, requested_value_date, value_date, description, refund_of) "
            + "VALUES (?, ?, ?, ?, ?, ?)";
    private static final String INSERT_ENTRY = "INSERT INTO kasa.entries "
            + "(transaction_position, line, account_id, side, amount, balance_after) VALUES (?, ?, ?, ?, ?, ?)";

    @Test
    void keepsAmountsAndBalancesExactlyAsWritten() throws SQLException {
        inRolledBackTransaction(connection -> {
            openAccounts(connection);
            postOrder(connection, 3, ORDER);
            execute(connection, INSERT_ENTRY, 3, 1, WALLET, "DEBIT", AMOUNT, new BigDecimal("-100.10"));
            execute(connection, INSERT_ENTRY, 3, 2, FEES, "CREDIT", AMOUNT, new BigDecimal("2500"));

            assertThat(decimals(connection, "SELECT amount FROM kasa.entries ORDER BY line"))
                    .containsExactly(new BigDecimal("100.10"), new BigDecimal("100.10"));
            assertThat(decimals(connection, "SELECT balance_after FROM kasa.entries ORDER BY line"))
                    .containsExactly(new BigDecimal("-100.10"), new BigDecimal("2500"));
        });
    }

    @Test
    void rejectsIdempotencyKeyUsedTwice() {
        assertRejected(UNIQUE_VIOLATION, connection -> {
            postOrder(connection, 1, ORDER);
            postOrder(connection, 2, ORDER);
        });
    }

    @Test
    void rejectsTransactionLinkedToAnotherKindOfChainRecord() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            insertChainRecord(connection, 1, "account-opened");
            execute(connection, INSERT_TRANSACTION, 1, ORDER, null, VALUE_DATE, null, null);
        });
    }

    @Test
    void linksRefundToOriginalTransaction() throws SQLException {
        inRolledBackTransaction(connection -> {
            postOrder(connection, 1, ORDER);
            insertChainRecord(connection, 2, TRANSACTION);
            execute(connection, INSERT_TRANSACTION, 2, "refund-1", VALUE_DATE, VALUE_DATE, "Refund", ORDER);

            assertThat(count(connection, "SELECT count(*) FROM kasa.transactions WHERE refund_of = 'order-1'"))
                    .isEqualTo(1);
        });
    }

    @Test
    void rejectsRefundOfUnknownTransaction() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            insertChainRecord(connection, 1, TRANSACTION);
            execute(connection, INSERT_TRANSACTION, 1, "refund-1", null, VALUE_DATE, null, ORDER);
        });
    }

    @Test
    void rejectsEntryOfUnknownTransaction() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            openAccounts(connection);
            execute(connection, INSERT_ENTRY, 3, 1, WALLET, "DEBIT", AMOUNT, AMOUNT);
        });
    }

    @Test
    void rejectsEntryOfUnknownAccount() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            postOrder(connection, 1, ORDER);
            execute(connection, INSERT_ENTRY, 1, 1, WALLET, "DEBIT", AMOUNT, AMOUNT);
        });
    }

    @Test
    void rejectsUnknownSide() {
        assertRejected(CHECK_VIOLATION, connection -> {
            openAccounts(connection);
            postOrder(connection, 3, ORDER);
            execute(connection, INSERT_ENTRY, 3, 1, WALLET, "LEFT", AMOUNT, AMOUNT);
        });
    }

    @Test
    void rejectsAmountThatIsNotPositive() {
        assertRejected(CHECK_VIOLATION, connection -> {
            openAccounts(connection);
            postOrder(connection, 3, ORDER);
            execute(connection, INSERT_ENTRY, 3, 1, WALLET, "DEBIT", BigDecimal.ZERO, BigDecimal.ZERO);
        });
    }

    @Test
    void rejectsLineNumberThatIsNotPositive() {
        assertRejected(CHECK_VIOLATION, connection -> {
            openAccounts(connection);
            postOrder(connection, 3, ORDER);
            execute(connection, INSERT_ENTRY, 3, 0, WALLET, "DEBIT", AMOUNT, AMOUNT);
        });
    }

    @Test
    void rejectsLineNumberUsedTwiceInTransaction() {
        assertRejected(UNIQUE_VIOLATION, connection -> {
            openAccounts(connection);
            postOrder(connection, 3, ORDER);
            execute(connection, INSERT_ENTRY, 3, 1, WALLET, "DEBIT", AMOUNT, AMOUNT);
            execute(connection, INSERT_ENTRY, 3, 1, FEES, "CREDIT", AMOUNT, AMOUNT);
        });
    }

    private static void openAccounts(Connection connection) throws SQLException {
        openAccount(connection, 1, WALLET);
        openAccount(connection, 2, FEES);
    }

    private static void postOrder(Connection connection, long position, String key) throws SQLException {
        insertChainRecord(connection, position, TRANSACTION);
        execute(connection, INSERT_TRANSACTION, position, key, null, VALUE_DATE, null, null);
    }

    private static List<BigDecimal> decimals(Connection connection, String query) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(query);
             ResultSet result = statement.executeQuery()) {
            List<BigDecimal> values = new ArrayList<>();
            while (result.next()) {
                values.add(result.getBigDecimal(1));
            }
            return values;
        }
    }
}
