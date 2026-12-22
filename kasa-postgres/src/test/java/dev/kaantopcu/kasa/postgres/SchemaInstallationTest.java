package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.StoreLedger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaInstallationTest {

    private static final String SCRIPT = "/kasa/schema/V1__create_tables.sql";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T09:00:00Z"), ZoneOffset.UTC);
    private static final Account WALLET =
            Account.creditNormal("seller:42:wallet", Currency.getInstance("TRY"), BalancePolicy.nonNegative());

    @Test
    void installsNextToMigrationsOfTheApplication() throws SQLException {
        DataSource shop = TestDatabase.createDatabase("shop_with_flyway");

        Flyway.configure().dataSource(shop).load().migrate();
        TestDatabase.installKasa(shop);

        assertLedgerWorksOn(shop);
    }

    @Test
    void installsByRunningTheScriptAlone() throws SQLException, IOException {
        DataSource shop = TestDatabase.createDatabase("shop_without_flyway");

        try (Connection connection = shop.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(script());
        }

        assertLedgerWorksOn(shop);
    }

    @Test
    void explainsWhatToDoWhenTablesAreMissing() throws SQLException {
        DataSource shop = TestDatabase.createDatabase("shop_without_tables");
        StoreLedger ledger = new StoreLedger(new PostgresLedgerStore(shop), CLOCK);

        assertThatThrownBy(() -> ledger.open(WALLET))
                .isInstanceOf(PostgresStoreException.class)
                .hasMessageContaining("Run the SQL scripts from kasa/schema");
    }

    private static void assertLedgerWorksOn(DataSource dataSource) {
        StoreLedger ledger = new StoreLedger(new PostgresLedgerStore(dataSource), CLOCK);

        ledger.open(WALLET);

        assertThat(ledger.balance(WALLET).isZero()).isTrue();
    }

    private static String script() throws IOException {
        try (InputStream script = PostgresLedgerStore.class.getResourceAsStream(SCRIPT)) {
            return new String(script.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
