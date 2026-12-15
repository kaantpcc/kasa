package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Currency;

import static dev.kaantopcu.kasa.core.account.BalancePolicy.nonNegative;
import static dev.kaantopcu.kasa.core.account.BalancePolicy.unlimited;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

abstract class LedgerTimeContractTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Currency USD = Currency.getInstance("USD");
    private static final Instant START = Instant.parse("2026-11-16T09:00:00Z");
    private static final Account CUSTOMER_PAYMENTS = account("customer-payments", Side.DEBIT, unlimited());
    private static final Account SELLER_WALLET = account("seller:42:wallet", Side.CREDIT, nonNegative());
    private static final IdempotencyKey ORDER_KEY = new IdempotencyKey("order-1");

    private AdjustableClock clock;
    private Ledger ledger;

    protected abstract Ledger createLedger(Clock clock);

    @BeforeEach
    void createLedgerWithOpenAccounts() {
        clock = new AdjustableClock(START, ZoneOffset.UTC);
        ledger = openedLedger(clock);
    }

    @Test
    void stampsTransactionWithClockTime() {
        ledger.post(sale().build());

        assertThat(postedOrder(ledger).recordedAt()).isEqualTo(START);
    }

    @Test
    void stampsTransactionWithClockTimeToMicrosecond() {
        Ledger nanosecondLedger = openedLedger(new AdjustableClock(START.plusNanos(123_456_789), ZoneOffset.UTC));

        nanosecondLedger.post(sale().build());

        assertThat(postedOrder(nanosecondLedger).recordedAt()).isEqualTo(START.plusNanos(123_456_000));
    }

    @Test
    void keepsPostedTransactionContent() {
        Transaction sale = sale().description("Order 1 payment").build();

        ledger.post(sale);

        assertThat(postedOrder(ledger).transaction()).isEqualTo(sale);
    }

    @Test
    void usesRecordingDayAsDefaultValueDate() {
        ledger.post(sale().build());

        assertThat(postedOrder(ledger).valueDate()).isEqualTo(LocalDate.of(2026, 11, 16));
    }

    @Test
    void readsRecordingDayInClockTimeZone() {
        Clock lateEveningUtc = new AdjustableClock(Instant.parse("2026-11-16T22:30:00Z"), ZoneId.of("Europe/Istanbul"));
        Ledger istanbulLedger = openedLedger(lateEveningUtc);

        istanbulLedger.post(sale().build());

        assertThat(postedOrder(istanbulLedger).valueDate()).isEqualTo(LocalDate.of(2026, 11, 17));
    }

    @Test
    void keepsValueDateGivenInTransaction() {
        ledger.post(sale().valueDate(LocalDate.of(2026, 11, 20)).build());

        assertThat(postedOrder(ledger).valueDate()).isEqualTo(LocalDate.of(2026, 11, 20));
    }

    @Test
    void returnsEmptyForUnknownKey() {
        assertThat(ledger.posted(new IdempotencyKey("order-999"))).isEmpty();
    }

    @Test
    void doesNotKeepRejectedTransaction() {
        Transaction payoutWithoutFunds = Transaction.builder("payout-1")
                .debit(SELLER_WALLET, lira("100.00"))
                .credit(CUSTOMER_PAYMENTS, lira("100.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(payoutWithoutFunds))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(ledger.posted(new IdempotencyKey("payout-1"))).isEmpty();
    }

    @Test
    void stampsReversalWithItsOwnTime() {
        ledger.post(sale().build());
        clock.advance(Duration.ofHours(1));

        ledger.reverse(ORDER_KEY);

        PostedTransaction reversal = ledger.posted(new IdempotencyKey("order-1:reversal")).orElseThrow();
        assertThat(reversal.recordedAt()).isEqualTo(START.plus(Duration.ofHours(1)));
    }

    @Test
    void reversalIsLinkedToOriginalTransaction() {
        ledger.post(sale().build());

        ledger.reverse(ORDER_KEY);

        assertThat(postedReversal().transaction().refundOf()).contains(ORDER_KEY);
    }

    @Test
    void reversalCarriesOriginalValueDate() {
        ledger.post(sale().valueDate(LocalDate.of(2026, 11, 20)).build());
        clock.advance(Duration.ofDays(1));

        ledger.reverse(ORDER_KEY);

        assertThat(postedReversal().valueDate()).isEqualTo(LocalDate.of(2026, 11, 20));
    }

    @Test
    void reversalUsesOriginalRecordingDayWhenOriginalHadNoValueDate() {
        ledger.post(sale().build());
        clock.advance(Duration.ofDays(2));

        ledger.reverse(ORDER_KEY);

        assertThat(postedReversal().valueDate()).isEqualTo(LocalDate.of(2026, 11, 16));
    }

    @Test
    void keepsFirstRecordedTimeWhenTransactionIsRetried() {
        ledger.post(sale().build());
        clock.advance(Duration.ofHours(1));

        ledger.post(sale().build());

        assertThat(postedOrder(ledger).recordedAt()).isEqualTo(START);
    }

    @Test
    void neverRecordsEarlierThanPreviousTransaction() {
        ledger.post(sale().build());
        clock.advance(Duration.ofHours(-1));

        ledger.post(Transaction.builder("order-2")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(SELLER_WALLET, lira("100.00"))
                .build());

        assertThat(ledger.posted(new IdempotencyKey("order-2")).orElseThrow().recordedAt()).isEqualTo(START);
    }

    @Test
    void balanceAsOfCountsOnlyTransactionsRecordedBefore() {
        ledger.post(sale().build());
        clock.advance(Duration.ofHours(1));
        ledger.post(secondSale());

        Money balance = ledger.balanceAsOf(SELLER_WALLET, START.plus(Duration.ofMinutes(30)));

        assertThat(balance).isEqualTo(lira("900.00"));
    }

    @Test
    void balanceAsOfExcludesTransactionRecordedExactlyAtThatInstant() {
        ledger.post(sale().build());

        assertThat(ledger.balanceAsOf(SELLER_WALLET, START)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void balanceAsOfLaterInstantMatchesCurrentBalance() {
        ledger.post(sale().build());
        clock.advance(Duration.ofHours(1));
        ledger.post(secondSale());

        Money balance = ledger.balanceAsOf(SELLER_WALLET, START.plus(Duration.ofDays(1)));

        assertThat(balance).isEqualTo(ledger.balance(SELLER_WALLET));
    }

    @Test
    void balanceAsOfIncludesTransactionRecordedWhileClockWasBehind() {
        ledger.post(sale().build());
        clock.advance(Duration.ofHours(-1));
        ledger.post(secondSale());

        Money balance = ledger.balanceAsOf(SELLER_WALLET, START.plus(Duration.ofMinutes(1)));

        assertThat(balance).isEqualTo(lira("1000.00"));
    }

    @Test
    void rejectsBalanceAsOfForAccountThatIsNotOpened() {
        Account misspelledWallet = account("seler:42:wallet", Side.CREDIT, nonNegative());

        assertThatThrownBy(() -> ledger.balanceAsOf(misspelledWallet, START))
                .isInstanceOf(AccountNotOpenException.class);
    }

    @Test
    void rejectsNullInstantForBalanceAsOf() {
        assertThatThrownBy(() -> ledger.balanceAsOf(SELLER_WALLET, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("asOf");
    }

    @Test
    void statementShowsOpeningBalanceLinesAndClosingBalance() {
        postTwoSalesAnHourApart();

        Statement statement = ledger.statement(SELLER_WALLET, START.plus(Duration.ofMinutes(30)), START.plus(Duration.ofHours(2)));

        assertThat(statement.openingBalance()).isEqualTo(lira("900.00"));
        assertThat(statement.lines()).hasSize(1);
        assertThat(statement.lines().getFirst().balanceAfter()).isEqualTo(lira("1000.00"));
        assertThat(statement.closingBalance()).isEqualTo(lira("1000.00"));
    }

    @Test
    void statementLineCarriesPostedTransactionDetails() {
        ledger.post(sale().valueDate(LocalDate.of(2026, 11, 20)).description("Order 1 payment").build());

        StatementLine line = ledger.statement(SELLER_WALLET, START, START.plus(Duration.ofHours(1))).lines().getFirst();

        assertThat(line.posted().recordedAt()).isEqualTo(START);
        assertThat(line.posted().valueDate()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(line.posted().transaction().description()).contains("Order 1 payment");
        assertThat(line.entry()).isEqualTo(new Entry(SELLER_WALLET, lira("900.00"), Side.CREDIT));
        assertThat(line.balanceAfter()).isEqualTo(lira("900.00"));
    }

    @Test
    void statementIncludesLineRecordedAtStartOfPeriod() {
        postTwoSalesAnHourApart();

        Statement statement = ledger.statement(SELLER_WALLET, START.plus(Duration.ofHours(1)), START.plus(Duration.ofHours(2)));

        assertThat(statement.lines())
                .extracting(line -> line.posted().transaction().idempotencyKey())
                .containsExactly(new IdempotencyKey("order-2"));
    }

    @Test
    void statementExcludesLineRecordedAtEndOfPeriod() {
        postTwoSalesAnHourApart();

        Statement statement = ledger.statement(SELLER_WALLET, START, START.plus(Duration.ofHours(1)));

        assertThat(statement.lines())
                .extracting(line -> line.posted().transaction().idempotencyKey())
                .containsExactly(ORDER_KEY);
        assertThat(statement.closingBalance()).isEqualTo(lira("900.00"));
    }

    @Test
    void emptyPeriodHasEqualOpeningAndClosingBalance() {
        ledger.post(sale().build());

        Statement statement = ledger.statement(SELLER_WALLET, START.plus(Duration.ofHours(1)), START.plus(Duration.ofHours(2)));

        assertThat(statement.lines()).isEmpty();
        assertThat(statement.openingBalance()).isEqualTo(lira("900.00"));
        assertThat(statement.closingBalance()).isEqualTo(lira("900.00"));
    }

    @Test
    void closingBalanceMatchesBalanceAsOfEndOfPeriod() {
        postTwoSalesAnHourApart();
        Instant end = START.plus(Duration.ofMinutes(90));

        Statement statement = ledger.statement(SELLER_WALLET, START.plus(Duration.ofMinutes(30)), end);

        assertThat(statement.closingBalance()).isEqualTo(ledger.balanceAsOf(SELLER_WALLET, end));
    }

    @Test
    void rejectsPeriodEndingBeforeItStarts() {
        Instant later = START.plus(Duration.ofHours(1));

        assertThatThrownBy(() -> ledger.statement(SELLER_WALLET, later, START))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Statement period must not end before it starts, got 2026-11-16T10:00:00Z to 2026-11-16T09:00:00Z");
    }

    @Test
    void trialBalanceShowsTotalsOfEachOpenAccount() {
        ledger.post(sale().build());

        TrialBalance trialBalance = ledger.trialBalance(START.plus(Duration.ofHours(1)));

        assertThat(trialBalance.lines()).containsExactly(
                new TrialBalanceLine(CUSTOMER_PAYMENTS, lira("900.00"), lira("0.00")),
                new TrialBalanceLine(SELLER_WALLET, lira("0.00"), lira("900.00")));
    }

    @Test
    void trialBalanceShowsBalanceOnEachAccountsNormalSide() {
        ledger.post(sale().build());

        TrialBalance trialBalance = ledger.trialBalance(START.plus(Duration.ofHours(1)));

        assertThat(trialBalance.lines())
                .extracting(TrialBalanceLine::balance)
                .containsExactly(lira("900.00"), lira("900.00"));
    }

    @Test
    void trialBalanceIsBalancedAfterSalesAndReversal() {
        postTwoSalesAnHourApart();
        ledger.reverse(ORDER_KEY);

        TrialBalance trialBalance = ledger.trialBalance(START.plus(Duration.ofDays(1)));

        assertThat(trialBalance.totalDebits(TRY)).isEqualTo(lira("1900.00"));
        assertThat(trialBalance.totalCredits(TRY)).isEqualTo(lira("1900.00"));
        assertThat(trialBalance.isBalanced()).isTrue();
    }

    @Test
    void trialBalanceExcludesTransactionsRecordedAtOrAfterAsOf() {
        postTwoSalesAnHourApart();

        TrialBalance trialBalance = ledger.trialBalance(START.plus(Duration.ofHours(1)));

        assertThat(trialBalance.totalDebits(TRY)).isEqualTo(lira("900.00"));
        assertThat(trialBalance.totalCredits(TRY)).isEqualTo(lira("900.00"));
    }

    @Test
    void trialBalanceListsAccountsWithoutMovementWithZeroTotals() {
        TrialBalance trialBalance = ledger.trialBalance(START);

        assertThat(trialBalance.lines()).containsExactly(
                new TrialBalanceLine(CUSTOMER_PAYMENTS, lira("0.00"), lira("0.00")),
                new TrialBalanceLine(SELLER_WALLET, lira("0.00"), lira("0.00")));
        assertThat(trialBalance.isBalanced()).isTrue();
    }

    @Test
    void trialBalanceTotalsEachCurrencySeparately() {
        Account dollarPayments = new Account(new AccountId("customer-payments-usd"), USD, Side.DEBIT, unlimited());
        Account dollarWallet = new Account(new AccountId("seller:42:wallet-usd"), USD, Side.CREDIT, nonNegative());
        ledger.open(dollarPayments);
        ledger.open(dollarWallet);
        ledger.post(sale().build());
        ledger.post(Transaction.builder("order-usd-1")
                .debit(dollarPayments, Money.of("50.00", USD))
                .credit(dollarWallet, Money.of("50.00", USD))
                .build());

        TrialBalance trialBalance = ledger.trialBalance(START.plus(Duration.ofHours(1)));

        assertThat(trialBalance.totalDebits(TRY)).isEqualTo(lira("900.00"));
        assertThat(trialBalance.totalDebits(USD)).isEqualTo(Money.of("50.00", USD));
        assertThat(trialBalance.totalCredits(USD)).isEqualTo(Money.of("50.00", USD));
        assertThat(trialBalance.isBalanced()).isTrue();
    }

    @Test
    void rejectsNullAsOfForTrialBalance() {
        assertThatThrownBy(() -> ledger.trialBalance(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("asOf");
    }

    @Test
    void rejectsStatementForAccountThatIsNotOpened() {
        Account misspelledWallet = account("seler:42:wallet", Side.CREDIT, nonNegative());

        assertThatThrownBy(() -> ledger.statement(misspelledWallet, START, START.plus(Duration.ofHours(1))))
                .isInstanceOf(AccountNotOpenException.class);
    }

    @Test
    void rejectsNullKeyForPosted() {
        assertThatThrownBy(() -> ledger.posted((IdempotencyKey) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("key");
    }

    @Test
    void firstPostedTransactionStartsChainFromGenesis() {
        ledger.post(sale().build());

        assertThat(postedOrder(ledger).previousHash()).isEqualTo(Hash.GENESIS);
    }

    @Test
    void eachPostedTransactionCarriesHashOfPreviousOne() {
        postTwoSalesAnHourApart();

        PostedTransaction second = ledger.posted(new IdempotencyKey("order-2")).orElseThrow();

        assertThat(second.previousHash()).isEqualTo(postedOrder(ledger).hash());
    }

    @Test
    void storesHashComputedFromPreviousHashAndContent() {
        ledger.post(sale().description("Order 1 payment").build());

        PostedTransaction posted = postedOrder(ledger);
        String content = HashChain.canonicalOfTransaction(posted.transaction(), posted.recordedAt(), posted.valueDate());

        assertThat(posted.hash()).isEqualTo(HashChain.hashOf(Hash.GENESIS, content));
    }

    @Test
    void retryOfAcceptedTransactionDoesNotExtendChain() {
        ledger.post(sale().build());
        ledger.post(sale().build());

        ledger.post(secondSale());

        PostedTransaction second = ledger.posted(new IdempotencyKey("order-2")).orElseThrow();
        assertThat(second.previousHash()).isEqualTo(postedOrder(ledger).hash());
    }

    @Test
    void rejectedTransactionDoesNotEnterChain() {
        ledger.post(sale().build());
        Transaction payoutWithoutFunds = Transaction.builder("payout-1")
                .debit(SELLER_WALLET, lira("1000.00"))
                .credit(CUSTOMER_PAYMENTS, lira("1000.00"))
                .build();
        assertThatThrownBy(() -> ledger.post(payoutWithoutFunds))
                .isInstanceOf(InsufficientFundsException.class);

        ledger.post(secondSale());

        PostedTransaction second = ledger.posted(new IdempotencyKey("order-2")).orElseThrow();
        assertThat(second.previousHash()).isEqualTo(postedOrder(ledger).hash());
    }

    @Test
    void untouchedLedgerHasIntactChain() {
        postTwoSalesAnHourApart();
        clock.advance(Duration.ofHours(-2));
        ledger.reverse(ORDER_KEY);

        assertThat(ledger.verifyChain()).isEmpty();
    }

    @Test
    void emptyLedgerHasIntactChain() {
        assertThat(ledger.verifyChain()).isEmpty();
    }

    private Ledger openedLedger(Clock ledgerClock) {
        Ledger openedLedger = createLedger(ledgerClock);
        openedLedger.open(CUSTOMER_PAYMENTS);
        openedLedger.open(SELLER_WALLET);
        return openedLedger;
    }

    private void postTwoSalesAnHourApart() {
        ledger.post(sale().build());
        clock.advance(Duration.ofHours(1));
        ledger.post(secondSale());
    }

    private PostedTransaction postedReversal() {
        return ledger.posted(new IdempotencyKey("order-1:reversal")).orElseThrow();
    }

    private static PostedTransaction postedOrder(Ledger ledger) {
        return ledger.posted(ORDER_KEY).orElseThrow();
    }

    private static Transaction.Builder sale() {
        return Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("900.00"))
                .credit(SELLER_WALLET, lira("900.00"));
    }

    private static Transaction secondSale() {
        return Transaction.builder("order-2")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(SELLER_WALLET, lira("100.00"))
                .build();
    }

    private static Money lira(String amount) {
        return Money.of(amount, TRY);
    }

    private static Account account(String id, Side normalBalance, BalancePolicy balancePolicy) {
        return new Account(new AccountId(id), TRY, normalBalance, balancePolicy);
    }
}
