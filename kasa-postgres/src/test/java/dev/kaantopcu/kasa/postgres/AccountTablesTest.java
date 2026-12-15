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
import static org.assertj.core.api.Assertions.assertThat;

class AccountTablesTest {

    private static final String OPENED = "account-opened";
    private static final String STATUS_CHANGED = "account-status-changed";
    private static final String MARKED_HELD = "account-marked-held";
    private static final String WALLET = "seller:42:wallet";
    private static final BigDecimal LIMIT = new BigDecimal("500.00");

    private static final String INSERT_ACCOUNT = "INSERT INTO kasa.accounts "
            + "(position, id, currency, normal_balance, balance_policy, overdraft_limit) VALUES (?, ?, ?, ?, ?, ?)";
    private static final String INSERT_STATUS_CHANGE =
            "INSERT INTO kasa.account_status_changes (position, account_id, status) VALUES (?, ?, ?)";
    private static final String INSERT_MARKING_HELD =
            "INSERT INTO kasa.held_accounts (position, account_id) VALUES (?, ?)";

    @Test
    void acceptsAccountsWithEveryBalancePolicy() throws SQLException {
        inRolledBackTransaction(connection -> {
            insertChainRecord(connection, 1, OPENED);
            insertChainRecord(connection, 2, OPENED);
            insertChainRecord(connection, 3, OPENED);
            execute(connection, INSERT_ACCOUNT, 1, "fees", "TRY", "CREDIT", "unlimited", null);
            execute(connection, INSERT_ACCOUNT, 2, "seller:42:wallet", "TRY", "CREDIT", "non-negative", null);
            execute(connection, INSERT_ACCOUNT, 3, "seller:43:wallet", "TRY", "CREDIT", "overdraft", LIMIT);

            assertThat(count(connection, "SELECT count(*) FROM kasa.accounts")).isEqualTo(3);
        });
    }

    @Test
    void rejectsOverdraftWithoutLimit() {
        assertRejected(CHECK_VIOLATION, connection -> {
            insertChainRecord(connection, 1, OPENED);
            execute(connection, INSERT_ACCOUNT, 1, WALLET, "TRY", "CREDIT", "overdraft", null);
        });
    }

    @Test
    void rejectsLimitWithoutOverdraft() {
        assertRejected(CHECK_VIOLATION, connection -> {
            insertChainRecord(connection, 1, OPENED);
            execute(connection, INSERT_ACCOUNT, 1, WALLET, "TRY", "CREDIT", "unlimited", LIMIT);
        });
    }

    @Test
    void rejectsLimitThatIsNotPositive() {
        assertRejected(CHECK_VIOLATION, connection -> {
            insertChainRecord(connection, 1, OPENED);
            execute(connection, INSERT_ACCOUNT, 1, WALLET, "TRY", "CREDIT", "overdraft", BigDecimal.ZERO);
        });
    }

    @Test
    void rejectsUnknownBalancePolicy() {
        assertRejected(CHECK_VIOLATION, connection -> {
            insertChainRecord(connection, 1, OPENED);
            execute(connection, INSERT_ACCOUNT, 1, WALLET, "TRY", "CREDIT", "credit-line", null);
        });
    }

    @Test
    void rejectsUnknownNormalBalance() {
        assertRejected(CHECK_VIOLATION, connection -> {
            insertChainRecord(connection, 1, OPENED);
            execute(connection, INSERT_ACCOUNT, 1, WALLET, "TRY", "LEFT", "unlimited", null);
        });
    }

    @Test
    void rejectsCurrencyThatIsNotIsoCode() {
        assertRejected(CHECK_VIOLATION, connection -> {
            insertChainRecord(connection, 1, OPENED);
            execute(connection, INSERT_ACCOUNT, 1, WALLET, "try", "CREDIT", "unlimited", null);
        });
    }

    @Test
    void rejectsAccountOpenedTwice() {
        assertRejected(UNIQUE_VIOLATION, connection -> {
            openWallet(connection, 1);
            openWallet(connection, 2);
        });
    }

    @Test
    void rejectsOpeningWithoutChainRecord() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection ->
                execute(connection, INSERT_ACCOUNT, 1, WALLET, "TRY", "CREDIT", "unlimited", null));
    }

    @Test
    void rejectsOpeningLinkedToAnotherKindOfChainRecord() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            insertChainRecord(connection, 1, "transaction");
            execute(connection, INSERT_ACCOUNT, 1, WALLET, "TRY", "CREDIT", "unlimited", null);
        });
    }

    @Test
    void keepsEveryStatusChangeOfAccount() throws SQLException {
        inRolledBackTransaction(connection -> {
            openWallet(connection, 1);
            changeStatus(connection, 2, "FROZEN");
            changeStatus(connection, 3, "OPEN");

            assertThat(count(connection, "SELECT count(*) FROM kasa.account_status_changes")).isEqualTo(2);
        });
    }

    @Test
    void rejectsUnknownStatus() {
        assertRejected(CHECK_VIOLATION, connection -> {
            openWallet(connection, 1);
            changeStatus(connection, 2, "PAUSED");
        });
    }

    @Test
    void rejectsStatusChangeOfUnknownAccount() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> changeStatus(connection, 1, "FROZEN"));
    }

    @Test
    void rejectsStatusChangeWithoutChainRecord() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            openWallet(connection, 1);
            execute(connection, INSERT_STATUS_CHANGE, 2, WALLET, "FROZEN");
        });
    }

    @Test
    void marksAccountHeld() throws SQLException {
        inRolledBackTransaction(connection -> {
            openWallet(connection, 1);
            markHeld(connection, 2);

            assertThat(count(connection, "SELECT count(*) FROM kasa.held_accounts")).isEqualTo(1);
        });
    }

    @Test
    void rejectsMarkingAccountHeldTwice() {
        assertRejected(UNIQUE_VIOLATION, connection -> {
            openWallet(connection, 1);
            markHeld(connection, 2);
            markHeld(connection, 3);
        });
    }

    @Test
    void rejectsMarkingOfUnknownAccount() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> markHeld(connection, 1));
    }

    @Test
    void rejectsMarkingWithoutChainRecord() {
        assertRejected(FOREIGN_KEY_VIOLATION, connection -> {
            openWallet(connection, 1);
            execute(connection, INSERT_MARKING_HELD, 2, WALLET);
        });
    }

    private static void openWallet(Connection connection, long position) throws SQLException {
        insertChainRecord(connection, position, OPENED);
        execute(connection, INSERT_ACCOUNT, position, WALLET, "TRY", "CREDIT", "unlimited", null);
    }

    private static void changeStatus(Connection connection, long position, String status) throws SQLException {
        insertChainRecord(connection, position, STATUS_CHANGED);
        execute(connection, INSERT_STATUS_CHANGE, position, WALLET, status);
    }

    private static void markHeld(Connection connection, long position) throws SQLException {
        insertChainRecord(connection, position, MARKED_HELD);
        execute(connection, INSERT_MARKING_HELD, position, WALLET);
    }
}
