package dev.kaantopcu.kasa.benchmarks;

import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.CommandLineOptions;
import org.openjdk.jmh.runner.options.OptionsBuilder;

public final class PostgresBenchmarkRunner {

    private static final int[] LEDGER_SIZES = {1_000, 1_000_000};

    private PostgresBenchmarkRunner() {
    }

    public static void main(String[] args) throws Exception {
        for (int transactions : LEDGER_SIZES) {
            System.out.println("Creating a ledger of " + transactions + " transactions");
            PostgresFixture.createLedger(transactions);
        }
        new Runner(new OptionsBuilder()
                .parent(new CommandLineOptions(args))
                .include(PostgresBenchmark.class.getSimpleName())
                .build()).run();
    }
}
