package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.ChainRecord;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.ledger.UnreadableRecordException;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresReadStoreChainTest extends WriteStoreTestCase {

    private static final Account CASH = Account.debitNormal("cash", TRY, BalancePolicy.unlimited());
    private static final Account WALLET =
            Account.creditNormal("seller:42:wallet", TRY, BalancePolicy.overdraft(Money.of("500.00", TRY)));
    private static final Account HELD = Account.creditNormal("seller:42:held", TRY, BalancePolicy.nonNegative());

    @Test
    void readsNothingFromEmptyChain() {
        assertThat(new PostgresReadStore(connection).chain()).isEmpty();
    }

    @Test
    void readsEveryKindOfRecordInRecordingOrder() {
        List<ChainRecord> recorded = recordEveryKind();

        assertThat(new PostgresReadStore(connection).chain()).containsExactlyElementsOf(recorded);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 6, 7})
    void readsWholeChainWhateverThePageSize(int pageSize) {
        List<ChainRecord> recorded = recordEveryKind();

        assertThat(atMostOneMoreThan(recorded, new ChainPages(new Sql(connection), pageSize)))
                .containsExactlyElementsOf(recorded);
    }

    @Test
    void readsChainAgainFromTheStart() {
        List<ChainRecord> recorded = recordEveryKind();
        Iterable<ChainRecord> chain = new ChainPages(new Sql(connection), 2);

        assertThat(atMostOneMoreThan(recorded, chain)).containsExactlyElementsOf(recorded);
        assertThat(atMostOneMoreThan(recorded, chain)).containsExactlyElementsOf(recorded);
    }

    @Test
    void refusesToReadPastTheLastRecord() {
        recordEveryKind();
        Iterator<ChainRecord> records = new ChainPages(new Sql(connection), 2).iterator();
        for (int read = 0; read < 6; read++) {
            records.next();
        }

        assertThat(records.hasNext()).isFalse();
        assertThatThrownBy(records::next)
                .isInstanceOf(NoSuchElementException.class)
                .hasMessage("The chain has no more records");
    }

    @Test
    void readsRecordsBeforeUnreadableOneThenNamesItsPosition() throws SQLException {
        List<ChainRecord> recorded = recordEveryKind();
        try (Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM kasa.entries WHERE transaction_position = 5");
        }
        Iterator<ChainRecord> records = new PostgresReadStore(connection).chain().iterator();

        assertThat(List.of(records.next(), records.next(), records.next(), records.next()))
                .isEqualTo(recorded.subList(0, 4));
        assertThatThrownBy(records::next)
                .isInstanceOfSatisfying(UnreadableRecordException.class, e -> assertThat(e.position()).isEqualTo(5))
                .hasMessage("Record 5 of the hash chain cannot be read")
                .hasCauseInstanceOf(NullPointerException.class);
    }

    @Test
    void doesNotTakeLostConnectionForUnreadableRecord() throws SQLException {
        Connection closed = TestDatabase.migrated().getConnection();
        closed.close();
        Iterator<ChainRecord> records = new PostgresReadStore(closed).chain().iterator();

        assertThatThrownBy(records::next).isInstanceOf(PostgresStoreException.class);
    }

    private static List<ChainRecord> atMostOneMoreThan(List<ChainRecord> expected, Iterable<ChainRecord> chain) {
        return StreamSupport.stream(chain.spliterator(), false).limit(expected.size() + 1L).toList();
    }

    private List<ChainRecord> recordEveryKind() {
        List<ChainRecord> recorded = new ArrayList<>();
        for (Account account : List.of(CASH, WALLET, HELD)) {
            AccountOpened opened = opening(account, recorded.size() + 1);
            store.open(opened);
            recorded.add(opened);
        }
        AccountMarkedHeld marked = new AccountMarkedHeld(HELD.id(), RECORDED_AT, hash(3), hash(4));
        store.markHeld(marked);
        recorded.add(marked);
        PostedTransaction posted = new PostedTransaction(Transaction.builder("order-1")
                .debit(CASH, Money.of("100.00", TRY))
                .credit(WALLET, Money.of("100.00", TRY))
                .build(), RECORDED_AT, LocalDate.of(2026, 12, 18), hash(4), hash(5));
        store.append(posted);
        recorded.add(posted);
        AccountStatusChanged frozen =
                new AccountStatusChanged(WALLET.id(), AccountStatus.FROZEN, RECORDED_AT, hash(5), hash(6));
        store.changeStatus(frozen);
        recorded.add(frozen);
        return recorded;
    }
}
