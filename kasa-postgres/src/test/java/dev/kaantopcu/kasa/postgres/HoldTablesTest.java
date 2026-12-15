package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;

import static dev.kaantopcu.kasa.postgres.SchemaFixture.CHECK_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.FOREIGN_KEY_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.UNIQUE_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.assertRejected;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.count;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.execute;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.inRolledBackTransaction;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.insertChainRecord;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.openAccount;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.postTransaction;
import static org.assertj.core.api.Assertions.assertThat;

class HoldTablesTest {

    private static final String WALLET = "seller:42:wallet";
    private static final String HELD = "seller:42:wallet:held";
    private static final String FEES = "fees";
    private static final String HOLD = "order-1";
    private static final String CAPTURE = "order-1:capture";
    private static final String RELEASE = "order-1:release";
    private static final BigDecimal AMOUNT = new BigDecimal("100.00");

    private static final String INSERT_HOLD = "INSERT INTO kasa.holds "
            + "(idempotency_key, available_account_id, held_account_id, amount) VALUES (?, ?, ?, ?)";
    private static final String INSERT_SETTLEMENT =
            "INSERT INTO kasa.hold_settlements (hold_key, settled_by) VALUES (?, ?)";

    @Test
    void acceptsCapturedHold() throws SQLException {
        inRolledBackTransaction(connection -> {
            placeHold(connection);
            postTransaction(connection, 6, CAPTURE);
            execute(connection, INSERT_SETTLEMENT, HOLD, CAPTURE);

            assertThat(count(connection, "SELECT count(*) FROM kasa.hold_settlements")).isEqualTo(1);
        });
    }

    @Test
    void acceptsReleasedHold() throws SQLException {
        inRolledBackTransaction(connection -> {
            placeHold(connection);
            postTransaction(connection, 6, RELEASE);
            execute(connection, INSERT_SETTLEMENT, HOLD, RELEASE);

            assertThat(count(connection, "SELECT count(*) FROM kasa.hold_settlements")).isEqualTo(1);
        });
    }

    @Test
    void rejectsHoldWithoutPlacingTransaction() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            openHoldableWallet(connection);
            execute(connection, INSERT_HOLD, HOLD, WALLET, HELD, AMOUNT);
        });
    }

    @Test
    void rejectsHoldOfUnknownAvailableAccount() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            openHoldableWallet(connection);
            postTransaction(connection, 5, HOLD);
            execute(connection, INSERT_HOLD, HOLD, "seller:43:wallet", HELD, AMOUNT);
        });
    }

    @Test
    void rejectsHoldOnAccountNotMarkedHeld() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            openHoldableWallet(connection);
            openAccount(connection, 5, FEES);
            postTransaction(connection, 6, HOLD);
            execute(connection, INSERT_HOLD, HOLD, WALLET, FEES, AMOUNT);
        });
    }

    @Test
    void rejectsHoldWithinOneAccount() {
        assertRejected(CHECK_VIOLATION, connection -> {
            openHoldableWallet(connection);
            postTransaction(connection, 5, HOLD);
            execute(connection, INSERT_HOLD, HOLD, HELD, HELD, AMOUNT);
        });
    }

    @Test
    void rejectsHoldAmountThatIsNotPositive() {
        assertRejected(CHECK_VIOLATION, connection -> {
            openHoldableWallet(connection);
            postTransaction(connection, 5, HOLD);
            execute(connection, INSERT_HOLD, HOLD, WALLET, HELD, BigDecimal.ZERO);
        });
    }

    @Test
    void rejectsSettlingHoldTwice() {
        assertRejected(UNIQUE_VIOLATION, connection -> {
            placeHold(connection);
            postTransaction(connection, 6, CAPTURE);
            postTransaction(connection, 7, RELEASE);
            execute(connection, INSERT_SETTLEMENT, HOLD, CAPTURE);
            execute(connection, INSERT_SETTLEMENT, HOLD, RELEASE);
        });
    }

    @Test
    void rejectsSettlementOfUnknownHold() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            postTransaction(connection, 1, CAPTURE);
            execute(connection, INSERT_SETTLEMENT, HOLD, CAPTURE);
        });
    }

    @Test
    void rejectsSettlementWithoutSettlingTransaction() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            placeHold(connection);
            execute(connection, INSERT_SETTLEMENT, HOLD, CAPTURE);
        });
    }

    @Test
    void rejectsSettlementByUnrelatedTransaction() {
        assertRejected(CHECK_VIOLATION, connection -> {
            placeHold(connection);
            postTransaction(connection, 6, "order-2");
            execute(connection, INSERT_SETTLEMENT, HOLD, "order-2");
        });
    }

    private static void openHoldableWallet(Connection connection) throws SQLException {
        openAccount(connection, 1, WALLET);
        openAccount(connection, 2, HELD);
        insertChainRecord(connection, 3, "account-marked-held");
        execute(connection, "INSERT INTO kasa.held_accounts (position, account_id) VALUES (?, ?)", 3, HELD);
    }

    private static void placeHold(Connection connection) throws SQLException {
        openHoldableWallet(connection);
        postTransaction(connection, 5, HOLD);
        execute(connection, INSERT_HOLD, HOLD, WALLET, HELD, AMOUNT);
    }
}
