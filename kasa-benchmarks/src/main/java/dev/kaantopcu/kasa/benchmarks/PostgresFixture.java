package dev.kaantopcu.kasa.benchmarks;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;
import dev.kaantopcu.kasa.postgres.PostgresLedgerStore;
import org.postgresql.ds.PGSimpleDataSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Currency;

final class PostgresFixture {

    private static final Currency TRY = Currency.getInstance("TRY");

    static final AccountId BUSY_SELLER = new AccountId("seller:0");
    static final Account BUSY_WALLET =
            Account.creditNormal("seller:0:wallet", TRY, BalancePolicy.nonNegative());

    private static final String SERVER = System.getProperty("kasa.benchmark.server",
            "jdbc:postgresql://localhost:25432/postgres?user=postgres&password=kasa");
    private static final String SCHEMA_SCRIPT = "/kasa/schema/V1__create_tables.sql";
    private static final String FILL_SCRIPT = "/fill_ledger.sql";
    private static final int TRANSACTIONS_PER_SELLER = 10;
    private static final Instant FIRST_RECORD = Instant.parse("2026-01-01T00:00:00Z");
    private static final Account PAYMENTS = Account.debitNormal("payments", TRY, BalancePolicy.unlimited());
    private static final Money SALE_AMOUNT = Money.of("100.00", TRY);

    private PostgresFixture() {
    }

    static void createLedger(int transactions) throws SQLException, IOException {
        run(dataSource("postgres"), "DROP DATABASE IF EXISTS " + databaseOf(transactions));
        run(dataSource("postgres"), "CREATE DATABASE " + databaseOf(transactions));

        PGSimpleDataSource database = ledgerOf(transactions);
        run(database, script(SCHEMA_SCRIPT, PostgresLedgerStore.class));
        run(database, script(FILL_SCRIPT, PostgresFixture.class).formatted(sellersIn(transactions), transactions));
        run(database, "VACUUM ANALYZE");
    }

    static PGSimpleDataSource ledgerOf(int transactions) {
        return dataSource(databaseOf(transactions));
    }

    static Instant recordedAtOfSale(int transactions, int sale) {
        return FIRST_RECORD.plusSeconds(1L + sellersIn(transactions) + sale);
    }

    static Transaction sale(String key) {
        return Transaction.builder(key)
                .debit(PAYMENTS, SALE_AMOUNT)
                .credit(BUSY_WALLET, SALE_AMOUNT)
                .build();
    }

    private static int sellersIn(int transactions) {
        return transactions / TRANSACTIONS_PER_SELLER;
    }

    private static String databaseOf(int transactions) {
        return "kasa_benchmark_" + transactions;
    }

    private static PGSimpleDataSource dataSource(String database) {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(SERVER);
        dataSource.setDatabaseName(database);
        return dataSource;
    }

    private static void run(PGSimpleDataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String script(String path, Class<?> owner) throws IOException {
        try (InputStream script = owner.getResourceAsStream(path)) {
            return new String(script.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
