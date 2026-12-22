package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.time.LocalDate;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerQueriesTest {

    private static final Instant RECORDED_AT = Instant.parse("2026-12-14T09:00:00Z");
    private static final LocalDate VALUE_DATE = LocalDate.of(2026, 12, 14);

    @Test
    void reportsFirstStoredTransactionWhoseHashDoesNotMatch() {
        InMemoryStore store = new InMemoryStore();
        PostedTransaction intact = PostingFixture.append(store, moneyIn("order-1", "100.00").build(), RECORDED_AT);
        PostedTransaction tampered = new PostedTransaction(moneyIn("order-2", "50.00").build(), RECORDED_AT, VALUE_DATE,
                intact.hash(), Hash.GENESIS);
        store.append(tampered);

        assertThat(new LedgerQueries(store).verifyChain())
                .contains(new BrokenRecord(2, BrokenRecord.Reason.HASH_MISMATCH));
    }

    @Test
    void reportsRecordThatStoreCannotRead() {
        ReadStore store = storeWhoseChainThrows(new UnreadableRecordException(3, new IllegalStateException("No entries")));

        assertThat(new LedgerQueries(store).verifyChain())
                .contains(new BrokenRecord(3, BrokenRecord.Reason.UNREADABLE));
    }

    @Test
    void doesNotReportStorageFailureAsBrokenRecord() {
        IllegalStateException connectionLost = new IllegalStateException("Connection lost");
        ReadStore store = storeWhoseChainThrows(connectionLost);

        assertThatThrownBy(() -> new LedgerQueries(store).verifyChain()).isSameAs(connectionLost);
    }

    private static ReadStore storeWhoseChainThrows(RuntimeException failure) {
        Iterable<ChainRecord> chain = () -> {
            throw failure;
        };
        return (ReadStore) Proxy.newProxyInstance(ReadStore.class.getClassLoader(), new Class<?>[] {ReadStore.class},
                (proxy, method, arguments) -> chain);
    }
}
