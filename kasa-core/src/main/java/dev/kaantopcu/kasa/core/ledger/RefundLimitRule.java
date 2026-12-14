package dev.kaantopcu.kasa.core.ledger;

final class RefundLimitRule implements PostingRule {

    @Override
    public void check(Posting posting) {
        posting.transaction().refundOf().ifPresent(originalKey -> requireWithinLimits(posting, originalKey));
    }

    private static void requireWithinLimits(Posting posting, IdempotencyKey originalKey) {
        RefundLimits limits = posting.refundLimits()
                .orElseThrow(() -> new TransactionNotFoundException(originalKey));
        posting.balanceChanges().forEach(limits::requireRefundable);
    }
}
