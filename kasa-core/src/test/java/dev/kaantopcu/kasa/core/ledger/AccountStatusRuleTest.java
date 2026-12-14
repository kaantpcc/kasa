package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyOut;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.state;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountStatusRuleTest {

    private final PostingRule rule = new AccountStatusRule();

    @ParameterizedTest
    @EnumSource(value = AccountStatus.class, names = {"OPEN", "FROZEN"})
    void acceptsMoneyIntoAccountThatIsNotClosed(AccountStatus status) {
        Posting posting = posting(moneyIn("order-1", "100.00").build(), status);

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void acceptsMoneyOutOfOpenAccount() {
        Posting posting = posting(moneyOut("payout-1", "100.00").build(), AccountStatus.OPEN);

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void rejectsMoneyOutOfFrozenAccount() {
        Posting posting = posting(moneyOut("payout-1", "100.00").build(), AccountStatus.FROZEN);

        assertThatThrownBy(() -> rule.check(posting))
                .isInstanceOf(AccountFrozenException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    @Test
    void rejectsMoneyIntoClosedAccount() {
        Posting posting = posting(moneyIn("order-1", "100.00").build(), AccountStatus.CLOSED);

        assertThatThrownBy(() -> rule.check(posting))
                .isInstanceOf(AccountClosedException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    @Test
    void reportsClosedAccountAsClosedWhenMoneyLeaves() {
        Posting posting = posting(moneyOut("payout-1", "100.00").build(), AccountStatus.CLOSED);

        assertThatThrownBy(() -> rule.check(posting)).isInstanceOf(AccountClosedException.class);
    }

    private static Posting posting(Transaction transaction, AccountStatus walletStatus) {
        return PostingFixture.posting(transaction,
                open(CUSTOMER_PAYMENTS, "500.00"), state(SELLER_WALLET, walletStatus, "500.00"));
    }
}
