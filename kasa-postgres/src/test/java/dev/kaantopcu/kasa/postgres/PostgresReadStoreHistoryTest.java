package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.StatementLine;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.ledger.TrialBalanceLine;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresReadStoreHistoryTest extends WriteStoreTestCase {

    private static final Instant NINE = Instant.parse("2026-12-19T09:00:00.000001Z");
    private static final Instant TEN = Instant.parse("2026-12-19T10:00:00.000001Z");
    private static final Instant ELEVEN = Instant.parse("2026-12-19T11:00:00.000001Z");
    private static final Account CASH = Account.debitNormal("cash", TRY, BalancePolicy.unlimited());
    private static final Account WALLET = Account.creditNormal("seller:42:wallet", TRY, BalancePolicy.nonNegative());
    private static final Account FEES = Account.creditNormal("fees", TRY, BalancePolicy.unlimited());

    private PostgresReadStore readStore;
    private PostedTransaction atNine;
    private PostedTransaction atTen;
    private PostedTransaction atEleven;

    @BeforeEach
    void recordThreeTransactions() {
        readStore = new PostgresReadStore(connection);
        store.open(opening(CASH, 1));
        store.open(opening(WALLET, 2));
        store.open(opening(FEES, 3));
        atNine = append(payment("order-1", "100.00"), NINE, 4);
        atTen = append(payment("order-2", "50.00"), TEN, 5);
        atEleven = append(Transaction.builder("payout-1")
                .debit(WALLET, lira("30.00"))
                .credit(CASH, lira("30.00"))
                .build(), ELEVEN, 6);
    }

    @Test
    void leavesOutTransactionRecordedAtTheBoundary() {
        assertThat(readStore.balanceBefore(WALLET, NINE)).isEqualTo(lira("0.00"));
        assertThat(readStore.balanceBefore(WALLET, TEN)).isEqualTo(lira("100.00"));
        assertThat(readStore.balanceBefore(WALLET, ELEVEN)).isEqualTo(lira("150.00"));
    }

    @Test
    void countsTransactionRecordedLessThanAMicrosecondBeforeBoundary() {
        assertThat(readStore.balanceBefore(WALLET, TEN.plusNanos(400))).isEqualTo(lira("150.00"));
    }

    @Test
    void acceptsTimesBeyondWhatTheDatabaseStores() {
        assertThat(readStore.balanceBefore(WALLET, Instant.MAX)).isEqualTo(lira("120.00"));
        assertThat(readStore.balanceBefore(WALLET, Instant.MIN)).isEqualTo(lira("0.00"));
    }

    @Test
    void readsEntriesInRecordingOrder() {
        assertThat(readStore.entriesOf(WALLET)).containsExactly(
                atNine.transaction().entries().getLast(),
                atTen.transaction().entries().getLast(),
                atEleven.transaction().entries().getFirst());
        assertThat(readStore.entriesOf(FEES)).isEmpty();
    }

    @Test
    void readsStatementLinesOfPeriodWithBalanceAfterEach() {
        assertThat(readStore.statementLines(WALLET, TEN, Instant.MAX)).containsExactly(
                new StatementLine(atTen, atTen.transaction().entries().getLast(), lira("150.00")),
                new StatementLine(atEleven, atEleven.transaction().entries().getFirst(), lira("120.00")));
    }

    @Test
    void keepsTransactionsRecordedAtTheSameTimeTogether() {
        PostedTransaction alsoAtEleven = append(payment("order-3", "10.00"), ELEVEN, 7);

        assertThat(readStore.balanceBefore(WALLET, ELEVEN)).isEqualTo(lira("150.00"));
        assertThat(readStore.balanceBefore(WALLET, Instant.MAX)).isEqualTo(lira("130.00"));
        assertThat(readStore.statementLines(WALLET, TEN, ELEVEN)).extracting(StatementLine::posted)
                .containsExactly(atTen);
        assertThat(readStore.statementLines(WALLET, ELEVEN, Instant.MAX)).extracting(StatementLine::posted)
                .containsExactly(atEleven, alsoAtEleven);
    }

    @Test
    void readsNoStatementLinesOfEmptyPeriod() {
        assertThat(readStore.statementLines(WALLET, NINE, NINE)).isEmpty();
    }

    @Test
    void totalsEveryOpenedAccountBeforeBoundaryInOpeningOrder() {
        assertThat(readStore.totalsBefore(ELEVEN)).containsExactly(
                new TrialBalanceLine(CASH, lira("150.00"), lira("0.00")),
                new TrialBalanceLine(WALLET, lira("0.00"), lira("150.00")),
                new TrialBalanceLine(FEES, lira("0.00"), lira("0.00")));
    }

    private PostedTransaction append(Transaction transaction, Instant recordedAt, long position) {
        PostedTransaction posted = new PostedTransaction(transaction, recordedAt, LocalDate.of(2026, 12, 18),
                hash(position - 1), hash(position));
        store.append(posted);
        return posted;
    }

    private static Transaction payment(String key, String amount) {
        return Transaction.builder(key)
                .debit(CASH, lira(amount))
                .credit(WALLET, lira(amount))
                .build();
    }

    private static Money lira(String amount) {
        return Money.of(amount, TRY);
    }
}
