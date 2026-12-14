package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.Side;
import org.junit.jupiter.api.Test;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.account;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.lira;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.posting;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BalancePolicyRuleTest {

    private final PostingRule rule = new BalancePolicyRule();

    @Test
    void acceptsPayoutOfEverythingThePolicyAllows() {
        Posting posting = payout("1100.00", "900.00", BalancePolicy.overdraft(lira("200.00")));

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void rejectsPayoutOfMoreThanThePolicyAllows() {
        Posting posting = payout("1100.01", "900.00", BalancePolicy.overdraft(lira("200.00")));

        assertThatThrownBy(() -> rule.check(posting))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient available balance in wallet: available 1100.00 TRY, requested 1100.01 TRY");
    }

    @Test
    void acceptsAnyPayoutWhenPolicyHasNoLimit() {
        Posting posting = payout("1000000.00", "0.00", BalancePolicy.unlimited());

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void acceptsMoneyInWhateverTheBalanceIs() {
        Account wallet = account("wallet", Side.CREDIT, BalancePolicy.nonNegative());
        Transaction deposit = Transaction.builder("deposit-1")
                .debit(CUSTOMER_PAYMENTS, lira("10.00"))
                .credit(wallet, lira("10.00"))
                .build();
        Posting posting = posting(deposit, open(CUSTOMER_PAYMENTS, "0.00"), open(wallet, "-50.00"));

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    private static Posting payout(String amount, String balance, BalancePolicy policy) {
        Account wallet = account("wallet", Side.CREDIT, policy);
        Transaction payout = Transaction.builder("payout-1")
                .debit(wallet, lira(amount))
                .credit(CUSTOMER_PAYMENTS, lira(amount))
                .build();
        return posting(payout, open(CUSTOMER_PAYMENTS, "0.00"), open(wallet, balance));
    }
}
