package dev.kaantopcu.kasa.benchmarks;

import dev.kaantopcu.kasa.core.ledger.Ledger;
import dev.kaantopcu.kasa.core.ledger.Statement;
import dev.kaantopcu.kasa.core.ledger.StoreLedger;
import dev.kaantopcu.kasa.core.money.Money;
import dev.kaantopcu.kasa.postgres.PostgresLedgerStore;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
public class PostgresBenchmark {

    private static final int SALES_IN_STATEMENT_PERIOD = 1_000;

    @Param({"1000", "1000000"})
    public int transactions;

    private Connection connection;
    private Ledger ledger;
    private Instant periodStart;
    private Instant periodEnd;
    private Instant longAgo;
    private long run;
    private int posted;

    @Setup
    public void connect() throws SQLException {
        connection = PostgresFixture.ledgerOf(transactions).getConnection();
        ledger = new StoreLedger(new PostgresLedgerStore(OpenConnection.from(connection)), Clock.systemUTC());
        periodStart = PostgresFixture.recordedAtOfSale(transactions, transactions - SALES_IN_STATEMENT_PERIOD + 1);
        periodEnd = PostgresFixture.recordedAtOfSale(transactions, transactions + 1);
        longAgo = PostgresFixture.recordedAtOfSale(transactions, transactions / 10);
        run = System.nanoTime();
    }

    @TearDown
    public void disconnect() throws SQLException {
        connection.close();
    }

    @Benchmark
    public void post() {
        ledger.post(PostgresFixture.sale("run-" + run + "-" + posted++));
    }

    @Benchmark
    public Money balance() {
        return ledger.balance(PostgresFixture.BUSY_WALLET);
    }

    @Benchmark
    public Money balanceAsOf() {
        return ledger.balanceAsOf(PostgresFixture.BUSY_WALLET, longAgo);
    }

    @Benchmark
    public Statement statement() {
        return ledger.statement(PostgresFixture.BUSY_WALLET, periodStart, periodEnd);
    }

    @Benchmark
    public Money balanceUnder() {
        return ledger.balanceUnder(PostgresFixture.BUSY_SELLER);
    }
}
