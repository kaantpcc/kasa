package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.Test;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.account;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.posting;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountsOpenedRuleTest {

    private final PostingRule rule = new AccountsOpenedRule();

    @Test
    void acceptsTransactionBetweenOpenedAccounts() {
        Posting posting = posting(moneyIn("order-1", "100.00").build(),
                open(CUSTOMER_PAYMENTS, "0.00"), open(SELLER_WALLET, "0.00"));

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void rejectsAccountThatWasNeverOpened() {
        Posting posting = posting(moneyIn("order-1", "100.00").build(), open(CUSTOMER_PAYMENTS, "0.00"));

        assertThatThrownBy(() -> rule.check(posting))
                .isInstanceOf(AccountNotOpenException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    @Test
    void rejectsAccountOpenedWithAnotherDefinition() {
        Account openedWallet = account("seller:42:wallet", Side.CREDIT, BalancePolicy.unlimited());
        Posting posting = posting(moneyIn("order-1", "100.00").build(),
                open(CUSTOMER_PAYMENTS, "0.00"), open(openedWallet, "0.00"));

        assertThatThrownBy(() -> rule.check(posting))
                .isInstanceOf(AccountDefinitionConflictException.class)
                .hasMessageContaining("seller:42:wallet");
    }
}
