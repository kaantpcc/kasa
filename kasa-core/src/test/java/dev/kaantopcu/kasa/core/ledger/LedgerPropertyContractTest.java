package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class LedgerPropertyContractTest {

    private static final Instant START = Instant.parse("2026-11-17T09:00:00Z");
    private static final int OPERATIONS_PER_RUN = 50;
    private static final long DEFAULT_SEED_COUNT = 200;
    private static final Duration JUST_AFTER = Duration.ofNanos(1);

    private List<String> history;
    private AdjustableClock clock;
    private Ledger ledger;
    private LedgerInvariants invariants;

    protected abstract Ledger createLedger(Clock clock);

    protected long seedCount() {
        return DEFAULT_SEED_COUNT;
    }

    LongStream seeds() {
        return LongStream.rangeClosed(1, seedCount());
    }

    @BeforeEach
    void openMarketplace() {
        history = new ArrayList<>();
        clock = new AdjustableClock(START, ZoneOffset.UTC);
        ledger = createLedger(clock);
        Marketplace.openAll(ledger);
        invariants = new LedgerInvariants(ledger, START);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void keepsInvariantsAfterEveryOperation(long seed) {
        OperationGenerator generator = generatorFor(seed);

        reportingHistoryOf(seed, () -> {
            for (int step = 1; step <= OPERATIONS_PER_RUN; step++) {
                apply(generator.next(step));
                invariants.checkAll(afterLastRecord());
            }
        });
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void releasesEveryActiveHoldAfterAnyOperations(long seed) {
        OperationGenerator generator = generatorFor(seed);

        reportingHistoryOf(seed, () -> {
            applyAll(generator);
            for (HoldableAccount seller : Marketplace.HOLDABLE_SELLERS) {
                ledger.activeHolds(seller).forEach(hold -> ledger.releaseHold(hold.key()));

                assertThat(ledger.activeHolds(seller)).isEmpty();
                assertThat(ledger.balance(seller.held())).isEqualTo(Money.zero(seller.held().currency()));
            }
        });
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void refundsWhateverIsLeftOfEverySaleAfterAnyOperations(long seed) {
        OperationGenerator generator = generatorFor(seed);

        reportingHistoryOf(seed, () -> {
            applyAll(generator);
            for (Sale sale : generator.sales()) {
                if (canStillBeRefunded(sale)) {
                    refundWhatIsLeftOf(sale);
                }

                assertThat(canStillBeRefunded(sale)).isFalse();
            }
        });
    }

    private OperationGenerator generatorFor(long seed) {
        return new OperationGenerator(new Random(seed), clock);
    }

    private void applyAll(OperationGenerator generator) {
        for (int step = 1; step <= OPERATIONS_PER_RUN; step++) {
            apply(generator.next(step));
        }
    }

    private boolean canStillBeRefunded(Sale sale) {
        return ledger.posted(sale.key()).isPresent()
                && ledger.status(sale.wallet()) != AccountStatus.CLOSED
                && leftOf(sale).isPositive();
    }

    private void refundWhatIsLeftOf(Sale sale) {
        Money left = leftOf(sale);
        ledger.unfreeze(sale.wallet());
        ledger.post(new Sale("top-up-for-" + sale.key(), sale.wallet(), left).transaction());
        ledger.post(sale.refund("last-refund-of-" + sale.key(), left));
    }

    private Money leftOf(Sale sale) {
        List<StatementLine> lines = ledger.statement(sale.wallet(), START, afterLastRecord()).lines();
        return new RefundHistory(sale.wallet(), lines).leftOf(new IdempotencyKey(sale.key()));
    }

    private void reportingHistoryOf(long seed, Runnable scenario) {
        try {
            scenario.run();
        } catch (RuntimeException | AssertionError failure) {
            throw new AssertionError(failureReport(seed), failure);
        }
    }

    private void apply(LedgerOperation operation) {
        history.add(operation.description());
        Snapshot before = snapshot();
        try {
            operation.applyTo(ledger);
        } catch (LedgerException rejected) {
            history.add("    rejected: " + rejected.getMessage());
            assertThat(snapshot())
                    .as("rejected operation leaves the ledger unchanged")
                    .isEqualTo(before);
        }
    }

    private Snapshot snapshot() {
        List<AccountStatus> statuses = Marketplace.ALL.stream()
                .map(ledger::status)
                .toList();
        List<Hold> activeHolds = Marketplace.HOLDABLE_SELLERS.stream()
                .flatMap(seller -> ledger.activeHolds(seller).stream())
                .toList();
        return new Snapshot(ledger.trialBalance(afterLastRecord()), statuses, activeHolds);
    }

    private Instant afterLastRecord() {
        return clock.instant().plus(JUST_AFTER);
    }

    private String failureReport(long seed) {
        return "Invariant broken with seed %d after these operations:%n%s"
                .formatted(seed, String.join(System.lineSeparator(), history));
    }

    private record Snapshot(TrialBalance trialBalance, List<AccountStatus> statuses, List<Hold> activeHolds) {
    }
}
