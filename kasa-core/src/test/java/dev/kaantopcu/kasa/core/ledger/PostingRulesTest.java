package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.CUSTOMER_PAYMENTS;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.SELLER_WALLET;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyOut;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.open;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.posting;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.refundPosting;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.state;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostingRulesTest {

    private static final Transaction SALE = moneyIn("order-1", "100.00").build();

    @Test
    void acceptsTransactionThatBreaksNoRule() {
        Transaction refund = moneyOut("refund-1", "100.00").refundOf("order-1").build();
        Posting posting = refundPosting(refund, SALE, List.of(),
                open(CUSTOMER_PAYMENTS, "100.00"), open(SELLER_WALLET, "100.00"));

        assertThatCode(() -> PostingRules.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void reportsAccountThatIsNotOpenBeforeUnknownRefund() {
        Posting posting = posting(moneyOut("refund-1", "100.00").refundOf("order-1").build());

        assertThatThrownBy(() -> PostingRules.check(posting)).isInstanceOf(AccountNotOpenException.class);
    }

    @Test
    void reportsExcessiveRefundBeforeFrozenAccount() {
        Transaction refund = moneyOut("refund-1", "100.01").refundOf("order-1").build();
        Posting posting = refundPosting(refund, SALE, List.of(),
                open(CUSTOMER_PAYMENTS, "100.00"), state(SELLER_WALLET, AccountStatus.FROZEN, "0.00"));

        assertThatThrownBy(() -> PostingRules.check(posting)).isInstanceOf(RefundExceedsOriginalException.class);
    }

    @Test
    void reportsFrozenAccountBeforeInsufficientFunds() {
        Posting posting = posting(moneyOut("payout-1", "100.00").build(),
                open(CUSTOMER_PAYMENTS, "0.00"), state(SELLER_WALLET, AccountStatus.FROZEN, "0.00"));

        assertThatThrownBy(() -> PostingRules.check(posting)).isInstanceOf(AccountFrozenException.class);
    }

    @Test
    void reportsInsufficientFundsWhenNoOtherRuleIsBroken() {
        Posting posting = posting(moneyOut("payout-1", "100.00").build(),
                open(CUSTOMER_PAYMENTS, "0.00"), open(SELLER_WALLET, "99.99"));

        assertThatThrownBy(() -> PostingRules.check(posting)).isInstanceOf(InsufficientFundsException.class);
    }
}
