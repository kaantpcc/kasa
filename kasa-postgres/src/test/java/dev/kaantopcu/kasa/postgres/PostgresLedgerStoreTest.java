package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.LedgerStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Currency;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresLedgerStoreTest {

    private static final Account WALLET =
            Account.creditNormal("seller:42:wallet", Currency.getInstance("TRY"), BalancePolicy.nonNegative());

    private LedgerStore store;

    @BeforeEach
    void createStore() {
        store = TestLedgerDatabase.emptyLedgerStore();
    }

    @AfterEach
    void emptyTables() {
        TestLedgerDatabase.empty();
    }

    @Test
    void readsWhatWasWrittenBefore() {
        store.write(data -> data.open(WriteStoreTestCase.opening(WALLET, 1)));

        assertThat(walletOnRead()).isPresent();
    }

    @Test
    void keepsNothingOfChangeThatThrows() {
        IllegalStateException failure = new IllegalStateException("The change failed");

        assertThatThrownBy(() -> store.write(data -> {
            data.open(WriteStoreTestCase.opening(WALLET, 1));
            throw failure;
        })).isSameAs(failure);

        assertThat(walletOnRead()).isEmpty();
    }

    @Test
    void rejectsMissingDataSource() {
        assertThatThrownBy(() -> new PostgresLedgerStore(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("dataSource");
    }

    @Test
    void rejectsMissingQuery() {
        assertThatThrownBy(() -> store.read(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("query");
    }

    @Test
    void rejectsMissingChange() {
        assertThatThrownBy(() -> store.write(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("change");
    }

    private Optional<AccountState> walletOnRead() {
        return store.read(data -> data.findAccount(WALLET.id()));
    }
}
