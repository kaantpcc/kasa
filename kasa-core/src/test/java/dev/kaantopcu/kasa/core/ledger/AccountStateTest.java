package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.money.CurrencyMismatchException;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.Test;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.lira;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountStateTest {

    @Test
    void rejectsNullAccount() {
        assertThatThrownBy(() -> new AccountState(null, AccountStatus.OPEN, false, lira("0.00")))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("account");
    }

    @Test
    void rejectsNullStatus() {
        assertThatThrownBy(() -> new AccountState(SELLER_WALLET, null, false, lira("0.00")))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("status");
    }

    @Test
    void rejectsNullBalance() {
        assertThatThrownBy(() -> new AccountState(SELLER_WALLET, AccountStatus.OPEN, false, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("balance");
    }

    @Test
    void rejectsBalanceInOtherCurrency() {
        Money dollars = Money.of("10.00", "USD");

        assertThatThrownBy(() -> new AccountState(SELLER_WALLET, AccountStatus.OPEN, false, dollars))
                .isInstanceOf(CurrencyMismatchException.class);
    }
}
