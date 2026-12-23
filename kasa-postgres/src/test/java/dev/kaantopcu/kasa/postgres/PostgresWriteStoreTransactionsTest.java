package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.ChainTip;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.RefundChain;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresWriteStoreTransactionsTest extends WriteStoreTestCase {

    private static final LocalDate VALUE_DATE = LocalDate.of(2026, 12, 18);
    private static final Account CASH = Account.debitNormal("cash", TRY, BalancePolicy.unlimited());
    private static final Account WALLET = Account.creditNormal("seller:42:wallet", TRY,
            BalancePolicy.overdraft(Money.of("500.00", TRY)));

    @Test
    void startsWithEmptyChainTip() {
        assertThat(store.chainTip()).isEqualTo(ChainTip.EMPTY);
    }

    @Test
    void movesChainTipToLatestRecord() {
        openAccounts();
        PostedTransaction posted = posted(payment("order-1", "100.00").build(), 3);

        store.append(posted);

        assertThat(store.chainTip()).isEqualTo(new ChainTip(posted.hash(), RECORDED_AT));
    }

    @Test
    void findsNothingForKeyThatWasNotRecorded() {
        assertThat(store.findPosted(new IdempotencyKey("order-1"))).isEmpty();
    }

    @Test
    void findsTransactionExactlyAsRecorded() {
        openAccounts();
        PostedTransaction posted = posted(payment("order-1", "100.00")
                .valueDate(LocalDate.of(2026, 12, 17))
                .description("Order 1")
                .build(), 3);

        store.append(posted);

        assertThat(store.findPosted(new IdempotencyKey("order-1"))).contains(posted);
    }

    @Test
    void findsTransactionWithoutOptionalParts() {
        openAccounts();
        PostedTransaction posted = posted(payment("order-1", "100.00").build(), 3);

        store.append(posted);

        assertThat(store.findPosted(new IdempotencyKey("order-1"))).contains(posted);
    }

    @Test
    void findsRefundWithItsOriginal() {
        openAccounts();
        store.append(posted(payment("order-1", "100.00").build(), 3));
        PostedTransaction refund = posted(Transaction.builder("order-1:refund")
                .debit(WALLET, Money.of("40.00", TRY))
                .credit(CASH, Money.of("40.00", TRY))
                .refundOf("order-1")
                .build(), 4);

        store.append(refund);

        assertThat(store.findPosted(new IdempotencyKey("order-1:refund"))).contains(refund);
    }

    @Test
    void keepsEntriesInTheirOrder() {
        openAccounts();
        PostedTransaction posted = posted(Transaction.builder("order-1")
                .credit(WALLET, Money.of("15.00", TRY))
                .debit(CASH, Money.of("10.00", TRY))
                .debit(CASH, Money.of("5.00", TRY))
                .build(), 3);

        store.append(posted);

        assertThat(store.findPosted(new IdempotencyKey("order-1")))
                .map(found -> found.transaction().entries())
                .contains(posted.transaction().entries());
    }

    @Test
    void movesBalancesInNormalDirectionOfEachAccount() {
        openAccounts();
        store.append(posted(payment("order-1", "100.00").build(), 3));
        store.append(posted(Transaction.builder("order-1:refund")
                .debit(WALLET, Money.of("30.00", TRY))
                .credit(CASH, Money.of("30.00", TRY))
                .refundOf("order-1")
                .build(), 4));

        assertThat(store.findAccount(CASH.id())).map(AccountState::balance).contains(Money.of("70.00", TRY));
        assertThat(store.findAccount(WALLET.id())).map(AccountState::balance).contains(Money.of("70.00", TRY));
    }

    @Test
    void keepsBalanceAfterEveryLineWhenAccountRepeats() throws SQLException {
        openAccounts();

        store.append(posted(Transaction.builder("order-1")
                .debit(CASH, Money.of("10.00", TRY))
                .debit(CASH, Money.of("5.00", TRY))
                .debit(CASH, Money.of("2.00", TRY))
                .credit(WALLET, Money.of("17.00", TRY))
                .build(), 3));

        assertThat(balancesAfterEachLine())
                .containsExactly("cash 10.00", "cash 15.00", "cash 17.00", "seller:42:wallet 17.00");
    }

    @Test
    void findsNoRefundChainWhenOriginalIsUnknown() {
        assertThat(store.refundChainOf(new IdempotencyKey("order-1"))).isEmpty();
    }

    @Test
    void findsEmptyRefundChainWhenOriginalHasNoRefunds() {
        openAccounts();
        Transaction order = payment("order-1", "100.00").build();
        store.append(posted(order, 3));

        assertThat(store.refundChainOf(order.idempotencyKey())).contains(new RefundChain(order, List.of()));
    }

    @Test
    void findsRefundsOfRefundsInRefundChain() {
        openAccounts();
        Transaction order = payment("order-1", "100.00").build();
        Transaction refund = refund("refund-1", "order-1", "60.00");
        Transaction refundUndone = payment("refund-1-undone", "20.00").refundOf("refund-1").build();
        Transaction otherOrder = payment("order-2", "50.00").build();
        Transaction secondRefund = refund("refund-2", "order-1", "10.00");
        List<Transaction> recorded = List.of(order, refund, refundUndone, otherOrder,
                refund("refund-3", "order-2", "5.00"), secondRefund);
        for (int i = 0; i < recorded.size(); i++) {
            store.append(posted(recorded.get(i), i + 3));
        }

        assertThat(store.refundChainOf(order.idempotencyKey()))
                .contains(new RefundChain(order, List.of(refund, refundUndone, secondRefund)));
    }

    @Test
    void readsRefundChainWithSameNumberOfQueriesHoweverManyRefunds() {
        openAccounts();
        store.append(posted(payment("order-1", "100.00").build(), 3));
        store.append(posted(refund("refund-1", "order-1", "1.00"), 4));
        int queriesForOneRefund = queriesForRefundChainOf("order-1");

        for (int i = 2; i <= 10; i++) {
            store.append(posted(refund("refund-" + i, "order-1", "1.00"), i + 3));
        }

        assertThat(queriesForRefundChainOf("order-1")).isEqualTo(queriesForOneRefund);
    }

    @Test
    void recordsTransactionWithSameNumberOfStatementsHoweverManyEntries() {
        openAccounts();
        Transaction.Builder many = payment("order-2", "1.00");
        for (int i = 0; i < 10; i++) {
            many.debit(CASH, Money.of("1.00", TRY)).credit(WALLET, Money.of("1.00", TRY));
        }

        int statementsForTwoEntries = statementsToAppend(posted(payment("order-1", "1.00").build(), 3));

        assertThat(statementsToAppend(posted(many.build(), 4))).isEqualTo(statementsForTwoEntries);
    }

    private int statementsToAppend(PostedTransaction posted) {
        List<PreparedStatement> prepared = new ArrayList<>();
        new PostgresWriteStore(StatementRecorder.recordingInto(prepared, connection)).append(posted);
        return prepared.size();
    }

    private int queriesForRefundChainOf(String original) {
        List<PreparedStatement> prepared = new ArrayList<>();
        new PostgresWriteStore(StatementRecorder.recordingInto(prepared, connection))
                .refundChainOf(new IdempotencyKey(original));
        return prepared.size();
    }

    private void openAccounts() {
        store.open(opening(CASH, 1));
        store.open(opening(WALLET, 2));
    }

    private static Transaction refund(String key, String original, String amount) {
        return Transaction.builder(key)
                .debit(WALLET, Money.of(amount, TRY))
                .credit(CASH, Money.of(amount, TRY))
                .refundOf(original)
                .build();
    }

    private static Transaction.Builder payment(String key, String amount) {
        return Transaction.builder(key)
                .debit(CASH, Money.of(amount, TRY))
                .credit(WALLET, Money.of(amount, TRY));
    }

    private static PostedTransaction posted(Transaction transaction, long position) {
        return new PostedTransaction(transaction, RECORDED_AT, VALUE_DATE, hash(position - 1), hash(position));
    }

    private List<String> balancesAfterEachLine() throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT account_id, balance_after FROM kasa.entries ORDER BY transaction_position, line");
             ResultSet rows = statement.executeQuery()) {
            List<String> balances = new ArrayList<>();
            while (rows.next()) {
                balances.add(rows.getString("account_id") + " " + rows.getBigDecimal("balance_after"));
            }
            return balances;
        }
    }
}
