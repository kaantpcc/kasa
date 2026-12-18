package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresReadStoreAccountsTest extends WriteStoreTestCase {

    private PostgresReadStore readStore;

    @BeforeEach
    void createReadStore() {
        readStore = new PostgresReadStore(connection);
    }

    @Test
    void findsOpenedAccountWithItsState() {
        Account wallet = open("seller:42:wallet", 1);

        assertThat(readStore.findAccount(wallet.id())).contains(stateOf(wallet));
    }

    @Test
    void findsBranchAndEveryAccountUnderItInOpeningOrder() {
        Account wallet = open("seller:42:wallet", 1);
        open("seller:4:wallet", 2);
        Account branch = open("seller:42", 3);
        open("seller:420:wallet", 4);
        Account fees = open("seller:42:fees:card", 5);

        assertThat(readStore.accountsWithin(new AccountId("seller:42")))
                .containsExactly(stateOf(wallet), stateOf(branch), stateOf(fees));
    }

    @Test
    void findsNoAccountsOfUnknownBranch() {
        open("seller:42:wallet", 1);

        assertThat(readStore.accountsWithin(new AccountId("seller:4"))).isEmpty();
    }

    @Test
    void readsPatternCharactersInBranchLiterally() {
        Account matching = open("shop_1:wallet", 1);
        open("shopx1:wallet", 2);
        open("shop%:wallet", 3);

        assertThat(readStore.accountsWithin(new AccountId("shop_1"))).containsExactly(stateOf(matching));
    }

    private Account open(String id, long position) {
        Account account = Account.creditNormal(id, TRY, BalancePolicy.nonNegative());
        store.open(opening(account, position));
        return account;
    }

    private static AccountState stateOf(Account account) {
        return new AccountState(account, AccountStatus.OPEN, false, Money.zero(TRY));
    }
}
