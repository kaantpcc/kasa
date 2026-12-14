package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.account;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.state;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountRulesTest {

    private static final Account OTHER_DEFINITION =
            account("seller:42:wallet", Side.CREDIT, BalancePolicy.unlimited());

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = {"OPEN", "FROZEN"})
    void acceptsOpeningSameAccountAgain(AccountStatus status) {
        AccountState opened = state(SELLER_WALLET, status, "100.00");

        assertThatCode(() -> AccountRules.requireOpenableAgain(opened, SELLER_WALLET)).doesNotThrowAnyException();
    }

    @Test
    void rejectsOpeningSameIdWithAnotherDefinition() {
        AccountState opened = open(SELLER_WALLET, "0.00");

        assertThatThrownBy(() -> AccountRules.requireOpenableAgain(opened, OTHER_DEFINITION))
                .isInstanceOf(AccountDefinitionConflictException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    @Test
    void rejectsOpeningClosedAccountAgain() {
        AccountState closed = state(SELLER_WALLET, AccountStatus.CLOSED, "0.00");

        assertThatThrownBy(() -> AccountRules.requireOpenableAgain(closed, SELLER_WALLET))
                .isInstanceOf(AccountClosedException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    @Test
    void reportsAnotherDefinitionBeforeClosedAccount() {
        AccountState closed = state(SELLER_WALLET, AccountStatus.CLOSED, "0.00");

        assertThatThrownBy(() -> AccountRules.requireOpenableAgain(closed, OTHER_DEFINITION))
                .isInstanceOf(AccountDefinitionConflictException.class);
    }

    @Test
    void acceptsClosingEmptyAccountWithoutActiveHolds() {
        AccountState opened = open(SELLER_WALLET, "0.00");

        assertThatCode(() -> AccountRules.requireClosable(opened, 0)).doesNotThrowAnyException();
    }

    @Test
    void reportsActiveHoldsBeforeRemainingMoney() {
        AccountState opened = open(SELLER_WALLET, "100.00");

        assertThatThrownBy(() -> AccountRules.requireClosable(opened, 1))
                .isInstanceOf(ActiveHoldsException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "-0.01"})
    void rejectsClosingAccountWhoseBalanceIsNotZero(String balance) {
        AccountState opened = open(SELLER_WALLET, balance);

        assertThatThrownBy(() -> AccountRules.requireClosable(opened, 0))
                .isInstanceOf(NonZeroBalanceException.class)
                .hasMessageContaining("seller:42:wallet");
    }
}
