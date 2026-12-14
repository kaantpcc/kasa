package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyIn;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.moneyOut;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.posting;
import static dev.kaantopcu.kasa.core.ledger.PostingFixture.refundPosting;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefundLimitRuleTest {

    private static final Transaction SALE = moneyIn("order-1", "100.00").build();
    private static final Transaction FIRST_REFUND = moneyOut("refund-1", "60.00").refundOf("order-1").build();

    private final PostingRule rule = new RefundLimitRule();

    @Test
    void ignoresTransactionThatRefundsNothing() {
        Posting posting = posting(moneyOut("payout-1", "500.00").build());

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void rejectsRefundOfUnknownTransaction() {
        Posting posting = posting(FIRST_REFUND);

        assertThatThrownBy(() -> rule.check(posting))
                .isInstanceOf(TransactionNotFoundException.class)
                .hasMessageContaining("order-1");
    }

    @Test
    void acceptsRefundOfEverythingThatIsLeft() {
        Transaction refund = moneyOut("refund-2", "40.00").refundOf("order-1").build();
        Posting posting = refundPosting(refund, SALE, List.of(FIRST_REFUND));

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }

    @Test
    void rejectsRefundOfMoreThanWhatIsLeft() {
        Transaction refund = moneyOut("refund-2", "40.01").refundOf("order-1").build();
        Posting posting = refundPosting(refund, SALE, List.of(FIRST_REFUND));

        assertThatThrownBy(() -> rule.check(posting)).isInstanceOf(RefundExceedsOriginalException.class);
    }

    @Test
    void acceptsFullRefundWhenEarlierRefundWasGivenBack() {
        Transaction givenBack = moneyIn("refund-1-undone", "60.00").refundOf("refund-1").build();
        Transaction refund = moneyOut("refund-2", "100.00").refundOf("order-1").build();
        Posting posting = refundPosting(refund, SALE, List.of(FIRST_REFUND, givenBack));

        assertThatCode(() -> rule.check(posting)).doesNotThrowAnyException();
    }
}
