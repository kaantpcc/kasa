package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.ledger.Hold;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.StoreLedger;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RestrictedUserTest {

    private static final String DATABASE = "shop_with_restricted_user";
    private static final String APP_USER = "shop_app";
    private static final String ALLOW_READING_AND_ADDING = """
            GRANT USAGE ON SCHEMA kasa TO shop_app;
            GRANT SELECT, INSERT ON
                kasa.chain_records, kasa.accounts, kasa.account_status_changes, kasa.held_accounts,
                kasa.transactions, kasa.entries, kasa.holds, kasa.hold_settlements
            TO shop_app;
            """;
    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T09:00:00Z"), ZoneOffset.UTC);
    private static final Currency LIRA = Currency.getInstance("TRY");
    private static final Account PAYMENTS = Account.debitNormal("payments", LIRA, BalancePolicy.unlimited());
    private static final Account PAYOUTS = Account.creditNormal("payouts", LIRA, BalancePolicy.unlimited());
    private static final HoldableAccount SELLER = new HoldableAccount(
            Account.creditNormal("seller:42:wallet", LIRA, BalancePolicy.nonNegative()),
            Account.creditNormal("seller:42:held", LIRA, BalancePolicy.nonNegative()));

    private final DataSource app = TestDatabase.dataSource(DATABASE, APP_USER, APP_USER);

    @BeforeAll
    static void installForRestrictedUser() throws SQLException {
        DataSource owner = TestDatabase.createDatabase(DATABASE);
        TestDatabase.installKasa(owner);
        run(owner, "CREATE ROLE shop_app LOGIN PASSWORD 'shop_app'");
        run(owner, ALLOW_READING_AND_ADDING);
    }

    @Test
    void keepsLedgerWithoutPermissionToChangeRows() {
        StoreLedger ledger = new StoreLedger(new PostgresLedgerStore(app), CLOCK);

        ledger.open(PAYMENTS);
        ledger.open(PAYOUTS);
        ledger.openHoldable(SELLER);
        ledger.post(Transaction.builder("order-1")
                .debit(PAYMENTS, lira("900.00"))
                .credit(SELLER.available(), lira("900.00"))
                .build());
        ledger.placeHold(new Hold(new IdempotencyKey("payout-1"), SELLER, lira("500.00")));
        ledger.captureHold("payout-1", PAYOUTS, lira("400.00"));
        ledger.freeze(PAYOUTS);

        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("500.00"));
        assertThat(ledger.verifyChain()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE kasa.entries SET amount = 1",
            "DELETE FROM kasa.entries",
            "TRUNCATE kasa.entries CASCADE",
            "DROP TABLE kasa.entries CASCADE"
    })
    void cannotChangeWhatIsRecorded(String statement) {
        assertThatThrownBy(() -> run(app, statement))
                .isInstanceOfSatisfying(SQLException.class,
                        e -> assertThat(e.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE));
    }

    private static void run(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static Money lira(String amount) {
        return Money.of(amount, LIRA);
    }
}
