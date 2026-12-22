package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Currency;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static dev.kaantopcu.kasa.core.account.BalancePolicy.nonNegative;
import static dev.kaantopcu.kasa.core.account.BalancePolicy.overdraft;
import static dev.kaantopcu.kasa.core.account.BalancePolicy.unlimited;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

abstract class LedgerContractTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Currency USD = Currency.getInstance("USD");
    private static final Account CUSTOMER_PAYMENTS = account("customer-payments", Side.DEBIT, unlimited());
    private static final Account SELLER_WALLET = account("seller:42:wallet", Side.CREDIT, nonNegative());
    private static final Account COMMISSION = account("commission", Side.CREDIT, unlimited());
    private static final Account BANK = account("bank", Side.DEBIT, unlimited());
    private static final HoldableAccount SELLER = new HoldableAccount(
            SELLER_WALLET,
            account("seller:42:wallet:held", Side.CREDIT, nonNegative()));
    private static final Account CREDIT_CUSTOMER = account("customer:7:wallet", Side.CREDIT, overdraft(lira("500.00")));
    private static final HoldableAccount CREDIT_CUSTOMER_CARD = new HoldableAccount(
            CREDIT_CUSTOMER,
            account("customer:7:wallet:held", Side.CREDIT, nonNegative()));
    private static final IdempotencyKey HOLD_KEY = new IdempotencyKey("payout-1-hold");

    private Ledger ledger;

    protected abstract Ledger createLedger();

    @BeforeEach
    void createLedgerWithOpenAccounts() {
        ledger = createLedger();
        ledger.open(CUSTOMER_PAYMENTS);
        ledger.open(SELLER_WALLET);
        ledger.open(COMMISSION);
        ledger.open(BANK);
        ledger.open(SELLER.held());
        ledger.open(CREDIT_CUSTOMER);
        ledger.open(CREDIT_CUSTOMER_CARD.held());
    }

    @Test
    void returnsZeroBalanceWhenLedgerIsEmpty() {
        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void readsEachAccountBalanceOnItsNormalSide() {
        ledger.post(sale("order-1"));

        assertThat(ledger.balance(CUSTOMER_PAYMENTS)).isEqualTo(lira("1000.00"));
        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("900.00"));
        assertThat(ledger.balance(COMMISSION)).isEqualTo(lira("100.00"));
    }

    @Test
    void subtractsEntriesOnOppositeSideOfNormalBalance() {
        ledger.post(sale("order-1"));

        ledger.post(Transaction.builder("payout-1")
                .debit(SELLER_WALLET, lira("300.00"))
                .credit(BANK, lira("300.00"))
                .build());

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("600.00"));
    }

    @Test
    void addsUpEntriesFromSeveralTransactions() {
        ledger.post(sale("order-1"));
        ledger.post(sale("order-2"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("1800.00"));
    }

    @Test
    void ignoresTransactionPostedTwiceWithSameKey() {
        ledger.post(sale("order-1"));

        ledger.post(sale("order-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("900.00"));
    }

    @Test
    void keepsSingleCopyOfEntriesWhenTransactionIsPostedTwice() {
        ledger.post(sale("order-1"));

        ledger.post(sale("order-1"));

        assertThat(ledger.entries(SELLER_WALLET)).hasSize(1);
    }

    @Test
    void rejectsSameKeyUsedForDifferentTransaction() {
        ledger.post(sale("order-1"));
        Transaction differentOrder = Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("500.00"))
                .credit(SELLER_WALLET, lira("500.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(differentOrder))
                .isInstanceOf(IdempotencyKeyConflictException.class)
                .hasMessage("Idempotency key order-1 was already used for a different transaction");
    }

    @Test
    void keepsOriginalTransactionWhenKeyConflicts() {
        ledger.post(sale("order-1"));
        Transaction differentOrder = Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("500.00"))
                .credit(SELLER_WALLET, lira("500.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(differentOrder))
                .isInstanceOf(IdempotencyKeyConflictException.class);

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("900.00"));
    }

    @Test
    void rejectsSameKeyUsedWithDifferentDescription() {
        ledger.post(sale("order-1"));
        Transaction sameSaleWithDescription = Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("1000.00"))
                .credit(SELLER_WALLET, lira("900.00"))
                .credit(COMMISSION, lira("100.00"))
                .description("Order 1 payment")
                .build();

        assertThatThrownBy(() -> ledger.post(sameSaleWithDescription))
                .isInstanceOf(IdempotencyKeyConflictException.class);
    }

    @Test
    void rejectsSameKeyUsedWithDifferentRefundLink() {
        ledger.post(sale("order-1"));
        ledger.post(refund("refund-1", "order-1"));

        Transaction sameRefundForAnotherOrder = refund("refund-1", "order-2");

        assertThatThrownBy(() -> ledger.post(sameRefundForAnotherOrder))
                .isInstanceOf(IdempotencyKeyConflictException.class);
    }

    @Test
    void acceptsPartialRefund() {
        ledger.post(sale("order-1"));

        ledger.post(refund("refund-1", "order-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("600.00"));
        assertThat(ledger.balance(CUSTOMER_PAYMENTS)).isEqualTo(lira("700.00"));
    }

    @Test
    void acceptsSeveralRefundsUpToOriginalAmount() {
        ledger.post(sale("order-1"));

        ledger.post(refund("refund-1", "order-1"));
        ledger.post(refund("refund-2", "order-1"));
        ledger.post(refund("refund-3", "order-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsRefundsExceedingOriginalAmount() {
        ledger.post(sale("order-1"));
        ledger.post(refund("refund-1", "order-1"));
        ledger.post(refund("refund-2", "order-1"));
        ledger.post(refund("refund-3", "order-1"));
        Transaction oneRefundTooMany = refund("refund-4", "order-1");

        assertThatThrownBy(() -> ledger.post(oneRefundTooMany))
                .isInstanceOf(RefundExceedsOriginalException.class)
                .hasMessage("Refund exceeds what can be refunded on seller:42:wallet: refundable 0.00 TRY, requested 300.00 TRY");
    }

    @Test
    void writesNothingWhenRefundIsRejected() {
        ledger.post(sale("order-1"));
        ledger.post(refund("refund-1", "order-1"));
        ledger.post(refund("refund-2", "order-1"));
        ledger.post(refund("refund-3", "order-1"));
        Transaction oneRefundTooMany = refund("refund-4", "order-1");

        assertThatThrownBy(() -> ledger.post(oneRefundTooMany))
                .isInstanceOf(RefundExceedsOriginalException.class);

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
        assertThat(ledger.posted(new IdempotencyKey("refund-4"))).isEmpty();
    }

    @Test
    void ignoresRetryOfAcceptedRefund() {
        ledger.post(sale("order-1"));
        ledger.post(refund("refund-1", "order-1"));

        ledger.post(refund("refund-1", "order-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("600.00"));
    }

    @Test
    void rejectsRefundOfUnknownTransaction() {
        Transaction refundOfUnknownOrder = refund("refund-1", "order-404");

        assertThatThrownBy(() -> ledger.post(refundOfUnknownOrder))
                .isInstanceOf(TransactionNotFoundException.class)
                .hasMessage("No transaction posted with idempotency key order-404");
    }

    @Test
    void rejectsRefundToAccountThatWasNotInOriginal() {
        ledger.post(sale("order-1"));
        Transaction refundToBank = Transaction.builder("refund-1")
                .refundOf("order-1")
                .debit(SELLER_WALLET, lira("100.00"))
                .credit(BANK, lira("100.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(refundToBank))
                .isInstanceOf(RefundExceedsOriginalException.class)
                .hasMessage("Refund exceeds what can be refunded on bank: refundable 0.00 TRY, requested 100.00 TRY");
    }

    @Test
    void rejectsRefundInSameDirectionAsOriginal() {
        ledger.post(sale("order-1"));
        Transaction paysSellerAgain = Transaction.builder("refund-1")
                .refundOf("order-1")
                .credit(SELLER_WALLET, lira("100.00"))
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(paysSellerAgain))
                .isInstanceOf(RefundExceedsOriginalException.class)
                .hasMessage("Refund exceeds what can be refunded on seller:42:wallet: refundable 900.00 TRY, requested -100.00 TRY");
    }

    @Test
    void rejectsFullReversalAfterPartialRefund() {
        ledger.post(sale("order-1"));
        ledger.post(refund("refund-1", "order-1"));
        IdempotencyKey orderKey = new IdempotencyKey("order-1");

        assertThatThrownBy(() -> ledger.reverse(orderKey))
                .isInstanceOf(RefundExceedsOriginalException.class)
                .hasMessage("Refund exceeds what can be refunded on customer-payments: refundable 700.00 TRY, requested 1000.00 TRY");
    }

    @Test
    void rejectsRefundAfterFullReversal() {
        ledger.post(sale("order-1"));
        ledger.reverse(new IdempotencyKey("order-1"));
        Transaction lateRefund = refund("refund-1", "order-1");

        assertThatThrownBy(() -> ledger.post(lateRefund))
                .isInstanceOf(RefundExceedsOriginalException.class)
                .hasMessage("Refund exceeds what can be refunded on seller:42:wallet: refundable 0.00 TRY, requested 300.00 TRY");
    }

    @Test
    void allowsFullRefundAfterEarlierRefundIsReversed() {
        ledger.post(sale("order-1"));
        ledger.post(refund("refund-1", "order-1"));
        ledger.reverse("refund-1");

        ledger.post(Transaction.builder("refund-2")
                .refundOf("order-1")
                .debit(SELLER_WALLET, lira("900.00"))
                .credit(CUSTOMER_PAYMENTS, lira("900.00"))
                .build());

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void countsMoneyGivenBackToRefundTowardsOriginal() {
        ledger.post(sale("order-1"));
        ledger.post(refund("refund-1", "order-1"));
        ledger.post(Transaction.builder("refund-1-correction")
                .refundOf("refund-1")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(SELLER_WALLET, lira("100.00"))
                .build());
        Transaction tooLarge = Transaction.builder("refund-2")
                .refundOf("order-1")
                .debit(SELLER_WALLET, lira("701.00"))
                .credit(CUSTOMER_PAYMENTS, lira("701.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(tooLarge))
                .isInstanceOf(RefundExceedsOriginalException.class)
                .hasMessage("Refund exceeds what can be refunded on seller:42:wallet: refundable 700.00 TRY, requested 701.00 TRY");
    }

    @Test
    void rejectsReversingReversal() {
        ledger.post(sale("order-1"));
        ledger.reverse("order-1");

        assertThatThrownBy(() -> ledger.reverse("order-1:reversal"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Transaction order-1:reversal is a reversal and cannot be reversed; post the original again with a new key");

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
        assertThat(ledger.posted("order-1:reversal:reversal")).isEmpty();
    }

    @Test
    void ignoresEntriesOfAnotherAccounts() {
        ledger.post(sale("order-1"));

        assertThat(ledger.balance(BANK)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsNullTransaction() {
        assertThatThrownBy(() -> ledger.post(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("transaction");
    }

    @Test
    void rejectsNullAccount() {
        assertThatThrownBy(() -> ledger.balance(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("account");
    }

    @Test
    void returnsNoEntriesWhenAccountHasNoEntries() {
        ledger.post(sale("order-1"));

        assertThat(ledger.entries(BANK)).isEmpty();
    }

    @Test
    void returnsOnlyEntriesOfGivenAccountInPostingOrder() {
        ledger.post(sale("order-1"));
        ledger.post(Transaction.builder("payout-1")
                .debit(SELLER_WALLET, lira("300.00"))
                .credit(BANK, lira("300.00"))
                .build());

        assertThat(ledger.entries(SELLER_WALLET)).containsExactly(
                new Entry(SELLER_WALLET, lira("900.00"), Side.CREDIT),
                new Entry(SELLER_WALLET, lira("300.00"), Side.DEBIT));
    }

    @Test
    void doesNotAllowEntriesToBeModified() {
        ledger.post(sale("order-1"));

        assertThatThrownBy(() -> ledger.entries(SELLER_WALLET).add(
                new Entry(SELLER_WALLET, lira("50.00"), Side.CREDIT)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNullAccountForEntries() {
        assertThatThrownBy(() -> ledger.entries(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("account");
    }

    @Test
    void reversalCancelsOriginalTransaction() {
        ledger.post(sale("order-1"));

        ledger.reverse(new IdempotencyKey("order-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
        assertThat(ledger.balance(COMMISSION)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void keepsOriginalAndReversalEntries() {
        ledger.post(sale("order-1"));

        ledger.reverse(new IdempotencyKey("order-1"));

        assertThat(ledger.entries(SELLER_WALLET)).containsExactly(
                new Entry(SELLER_WALLET, lira("900.00"), Side.CREDIT),
                new Entry(SELLER_WALLET, lira("900.00"), Side.DEBIT));
    }

    @Test
    void ignoresSecondReversalOfSameTransaction() {
        ledger.post(sale("order-1"));
        ledger.reverse(new IdempotencyKey("order-1"));

        ledger.reverse(new IdempotencyKey("order-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsReversalOfUnknownTransaction() {
        assertThatThrownBy(() -> ledger.reverse(new IdempotencyKey("order-999")))
                .isInstanceOf(TransactionNotFoundException.class)
                .hasMessage("No transaction posted with idempotency key order-999");
    }

    @Test
    void reversesTransactionByTextKey() {
        ledger.post(sale("order-1"));

        ledger.reverse("order-1");

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void readsPostedTransactionByTextKey() {
        ledger.post(sale("order-1"));

        assertThat(ledger.posted("order-1")).isEqualTo(ledger.posted(new IdempotencyKey("order-1")));
        assertThat(ledger.posted("order-1")).isPresent();
    }

    @Test
    void capturesHoldByTextKey() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        ledger.captureHold("payout-1-hold", BANK, lira("300.00"));

        assertThat(ledger.balance(SELLER.held())).isEqualTo(Money.zero(TRY));
        assertThat(ledger.balance(BANK)).isEqualTo(lira("-300.00"));
    }

    @Test
    void releasesHoldByTextKey() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        ledger.releaseHold("payout-1-hold");

        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("600.00"));
    }

    @Test
    void rejectsNullTextKeys() {
        Money amount = lira("100.00");

        assertThatThrownBy(() -> ledger.reverse((String) null)).hasMessage("key");
        assertThatThrownBy(() -> ledger.posted((String) null)).hasMessage("key");
        assertThatThrownBy(() -> ledger.releaseHold((String) null)).hasMessage("holdKey");
        assertThatThrownBy(() -> ledger.captureHold((String) null, BANK, amount)).hasMessage("holdKey");
    }

    @Test
    void rejectsNullKeyForReversal() {
        assertThatThrownBy(() -> ledger.reverse((IdempotencyKey) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("key");
    }

    @Test
    void totalBalanceIncludesHeldAmount() {
        fundSeller("600.00");

        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        assertThat(ledger.totalBalance(SELLER)).isEqualTo(lira("600.00"));
    }

    @Test
    void totalBalanceDropsAfterCapture() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        ledger.captureHold(HOLD_KEY, BANK, lira("300.00"));

        assertThat(ledger.totalBalance(SELLER)).isEqualTo(lira("300.00"));
    }

    @Test
    void rejectsNullAccountForTotalBalance() {
        assertThatThrownBy(() -> ledger.totalBalance(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("account");
    }

    @Test
    void placeHoldMovesAmountWhenAvailableBalanceIsEnough() {
        fundSeller("600.00");

        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("300.00"));
        assertThat(ledger.balance(SELLER.held())).isEqualTo(lira("300.00"));
    }

    @Test
    void placeHoldAllowsHoldingEntireAvailableBalance() {
        fundSeller("600.00");

        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("600.00")));

        assertThat(ledger.balance(SELLER.available())).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsHoldWhenAvailableBalanceIsInsufficient() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        Hold secondHold = new Hold(new IdempotencyKey("payout-2-hold"), SELLER, lira("600.00"));

        assertThatThrownBy(() -> ledger.placeHold(secondHold))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient available balance in seller:42:wallet: available 300.00 TRY, requested 600.00 TRY");
    }

    @Test
    void keepsBalancesUnchangedWhenHoldIsRejected() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        Hold secondHold = new Hold(new IdempotencyKey("payout-2-hold"), SELLER, lira("600.00"));

        assertThatThrownBy(() -> ledger.placeHold(secondHold))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("300.00"));
        assertThat(ledger.balance(SELLER.held())).isEqualTo(lira("300.00"));
    }

    @Test
    void rejectsNullHold() {
        assertThatThrownBy(() -> ledger.placeHold(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("hold");
    }

    @Test
    void ignoresHoldPlacedTwiceWithSameKey() {
        fundSeller("300.00");
        Hold hold = new Hold(HOLD_KEY, SELLER, lira("300.00"));
        ledger.placeHold(hold);

        ledger.placeHold(hold);

        assertThat(ledger.balance(SELLER.available())).isEqualTo(Money.zero(TRY));
        assertThat(ledger.balance(SELLER.held())).isEqualTo(lira("300.00"));
    }

    @Test
    void rejectsHoldWithReusedKeyAndDifferentAmount() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        Hold differentHold = new Hold(HOLD_KEY, SELLER, lira("200.00"));

        assertThatThrownBy(() -> ledger.placeHold(differentHold))
                .isInstanceOf(IdempotencyKeyConflictException.class)
                .hasMessage("Idempotency key payout-1-hold was already used for a different transaction");
    }

    @Test
    void rejectsTransactionToAccountThatIsNotOpen() {
        Transaction toMisspelledWallet = saleToMisspelledWallet();

        assertThatThrownBy(() -> ledger.post(toMisspelledWallet))
                .isInstanceOf(AccountNotOpenException.class)
                .hasMessage("Account seler:42:wallet has not been opened");
    }

    @Test
    void writesNothingWhenTransactionTouchesAccountThatIsNotOpen() {
        Transaction toMisspelledWallet = saleToMisspelledWallet();

        assertThatThrownBy(() -> ledger.post(toMisspelledWallet))
                .isInstanceOf(AccountNotOpenException.class);

        assertThat(ledger.balance(CUSTOMER_PAYMENTS)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsReadingEntriesOfAccountThatIsNotOpen() {
        Account misspelledWallet = account("seler:42:wallet", Side.CREDIT, nonNegative());

        assertThatThrownBy(() -> ledger.entries(misspelledWallet))
                .isInstanceOf(AccountNotOpenException.class)
                .hasMessage("Account seler:42:wallet has not been opened");
    }

    @Test
    void rejectsListingActiveHoldsOfAccountThatIsNotOpen() {
        HoldableAccount unknownSeller = new HoldableAccount(
                account("seller:99:wallet", Side.CREDIT, nonNegative()),
                account("seller:99:wallet:held", Side.CREDIT, nonNegative()));

        assertThatThrownBy(() -> ledger.activeHolds(unknownSeller))
                .isInstanceOf(AccountNotOpenException.class)
                .hasMessage("Account seller:99:wallet has not been opened");
    }

    @Test
    void reversesPayoutBackIntoWallet() {
        ledger.post(sale("order-1"));
        ledger.post(payout("payout-1", SELLER_WALLET, "300.00"));

        ledger.reverse(new IdempotencyKey("payout-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("900.00"));
    }

    @Test
    void acceptsKeyOfRejectedTransactionForNextAttempt() {
        Transaction toMisspelledWallet = saleToMisspelledWallet();
        assertThatThrownBy(() -> ledger.post(toMisspelledWallet))
                .isInstanceOf(AccountNotOpenException.class);

        ledger.post(sale("order-1"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("900.00"));
    }

    @Test
    void rejectsOpeningSameIdWithDifferentDefinition() {
        Account sellerWalletInUsd = new Account(new AccountId("seller:42:wallet"), USD, Side.CREDIT, nonNegative());

        assertThatThrownBy(() -> ledger.open(sellerWalletInUsd))
                .isInstanceOf(AccountDefinitionConflictException.class)
                .hasMessage("Account seller:42:wallet is already open with a different definition");
    }

    @Test
    void rejectsOpeningSameIdWithDifferentBalancePolicy() {
        Account sellerWalletWithOverdraft = account("seller:42:wallet", Side.CREDIT, overdraft(lira("500.00")));

        assertThatThrownBy(() -> ledger.open(sellerWalletWithOverdraft))
                .isInstanceOf(AccountDefinitionConflictException.class)
                .hasMessage("Account seller:42:wallet is already open with a different definition");
    }

    @Test
    void ignoresOpeningSameAccountTwice() {
        ledger.post(sale("order-1"));

        ledger.open(SELLER_WALLET);

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("900.00"));
    }

    @Test
    void rejectsTransactionUsingDifferentDefinitionOfOpenAccount() {
        Transaction withWrongDefinition = Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("900.00"))
                .credit(account("seller:42:wallet", Side.DEBIT, nonNegative()), lira("900.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(withWrongDefinition))
                .isInstanceOf(AccountDefinitionConflictException.class)
                .hasMessage("Account seller:42:wallet is already open with a different definition");
    }

    @ParameterizedTest
    @MethodSource("readsOfAccountWithDifferentDefinition")
    void rejectsReadingWithDifferentDefinitionOfOpenAccount(Consumer<Ledger> read) {
        assertThatThrownBy(() -> read.accept(ledger))
                .isInstanceOf(AccountDefinitionConflictException.class)
                .hasMessageContaining("seller:42:wallet");
    }

    private static Stream<Consumer<Ledger>> readsOfAccountWithDifferentDefinition() {
        Account wallet = account("seller:42:wallet", Side.CREDIT, unlimited());
        HoldableAccount seller = new HoldableAccount(wallet, SELLER.held());
        return Stream.of(
                ledger -> ledger.balance(wallet),
                ledger -> ledger.balanceAsOf(wallet, Instant.EPOCH),
                ledger -> ledger.entries(wallet),
                ledger -> ledger.statement(wallet, Instant.EPOCH, Instant.EPOCH),
                ledger -> ledger.status(wallet),
                ledger -> ledger.totalBalance(seller),
                ledger -> ledger.activeHolds(seller));
    }

    @Test
    void rejectsBalanceOfAccountThatIsNotOpen() {
        assertThatThrownBy(() -> ledger.balance(account("seler:42:wallet", Side.CREDIT, nonNegative())))
                .isInstanceOf(AccountNotOpenException.class)
                .hasMessage("Account seler:42:wallet has not been opened");
    }

    @Test
    void rejectsNullAccountWhenOpening() {
        assertThatThrownBy(() -> ledger.open(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("account");
    }

    @Test
    void allowsPayoutOfEntireNonNegativeBalance() {
        fundSeller("200.00");

        ledger.post(payout("payout-1", SELLER_WALLET, "200.00"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsPayoutLargerThanNonNegativeBalance() {
        fundSeller("200.00");
        Transaction tooLargePayout = payout("payout-1", SELLER_WALLET, "1000.00");

        assertThatThrownBy(() -> ledger.post(tooLargePayout))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient available balance in seller:42:wallet: available 200.00 TRY, requested 1000.00 TRY");
    }

    @Test
    void reportsRejectedTransactionAsLedgerException() {
        fundSeller("200.00");
        Transaction tooLargePayout = payout("payout-1", SELLER_WALLET, "1000.00");

        assertThatThrownBy(() -> ledger.post(tooLargePayout))
                .isInstanceOf(LedgerException.class);
    }

    @Test
    void writesNothingWhenTransactionBreaksBalancePolicy() {
        fundSeller("200.00");
        Transaction tooLargePayout = payout("payout-1", SELLER_WALLET, "1000.00");

        assertThatThrownBy(() -> ledger.post(tooLargePayout))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("200.00"));
        assertThat(ledger.balance(BANK)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void ignoresRetryOfAcceptedPayoutAfterBalanceReachedZero() {
        fundSeller("200.00");
        ledger.post(payout("payout-1", SELLER_WALLET, "200.00"));

        ledger.post(payout("payout-1", SELLER_WALLET, "200.00"));

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void allowsUnlimitedAccountToGoNegative() {
        fundSeller("300.00");

        ledger.post(payout("payout-1", SELLER_WALLET, "300.00"));

        assertThat(ledger.balance(BANK)).isEqualTo(lira("-300.00"));
    }

    @Test
    void allowsOverdraftAccountToGoNegativeUpToItsLimit() {
        ledger.post(payout("purchase-1", CREDIT_CUSTOMER, "500.00"));

        assertThat(ledger.balance(CREDIT_CUSTOMER)).isEqualTo(lira("-500.00"));
    }

    @Test
    void rejectsTransactionBeyondOverdraftLimit() {
        depositToCreditCustomer("100.00");
        Transaction beyondLimit = payout("purchase-1", CREDIT_CUSTOMER, "600.01");

        assertThatThrownBy(() -> ledger.post(beyondLimit))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient available balance in customer:7:wallet: available 600.00 TRY, requested 600.01 TRY");
    }

    @Test
    void placeHoldUsesOverdraftLimit() {
        ledger.placeHold(new Hold(new IdempotencyKey("card-auth-1"), CREDIT_CUSTOMER_CARD, lira("500.00")));

        assertThat(ledger.balance(CREDIT_CUSTOMER)).isEqualTo(lira("-500.00"));
        assertThat(ledger.balance(CREDIT_CUSTOMER_CARD.held())).isEqualTo(lira("500.00"));
    }

    @Test
    void rejectsHoldBeyondOverdraftLimit() {
        Hold beyondLimit = new Hold(new IdempotencyKey("card-auth-1"), CREDIT_CUSTOMER_CARD, lira("500.01"));

        assertThatThrownBy(() -> ledger.placeHold(beyondLimit))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient available balance in customer:7:wallet: available 500.00 TRY, requested 500.01 TRY");
    }

    @Test
    void rejectsReleaseAfterCapture() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("300.00"));

        assertThatThrownBy(() -> ledger.releaseHold(HOLD_KEY))
                .isInstanceOf(HoldAlreadySettledException.class)
                .hasMessage("Hold payout-1-hold is already settled");
    }

    @Test
    void rejectsCaptureAfterRelease() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        ledger.releaseHold(HOLD_KEY);
        Money fullAmount = lira("300.00");

        assertThatThrownBy(() -> ledger.captureHold(HOLD_KEY, BANK, fullAmount))
                .isInstanceOf(HoldAlreadySettledException.class)
                .hasMessage("Hold payout-1-hold is already settled");
    }

    @Test
    void rejectsSettlingHoldTwiceWhileAnotherHoldKeepsHeldBalance() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        ledger.placeHold(new Hold(new IdempotencyKey("payout-2-hold"), SELLER, lira("300.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("300.00"));

        assertThatThrownBy(() -> ledger.releaseHold(HOLD_KEY))
                .isInstanceOf(HoldAlreadySettledException.class);

        assertThat(ledger.balance(SELLER.held())).isEqualTo(lira("300.00"));
        assertThat(ledger.balance(SELLER.available())).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsReversingHoldPlacement() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        assertThatThrownBy(() -> ledger.reverse(HOLD_KEY))
                .isInstanceOf(HeldAccountPostingException.class)
                .hasMessage("Held account seller:42:wallet:held changes only through placeHold, captureHold and releaseHold");

        assertThat(ledger.balance(SELLER.held())).isEqualTo(lira("300.00"));
        assertThat(ledger.activeHolds(SELLER)).hasSize(1);
    }

    @Test
    void rejectsReversingHoldCapture() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("200.00"));
        IdempotencyKey captureKey = new IdempotencyKey("payout-1-hold:capture");

        assertThatThrownBy(() -> ledger.reverse(captureKey))
                .isInstanceOf(HeldAccountPostingException.class);

        assertThat(ledger.balance(SELLER.held())).isEqualTo(Money.zero(TRY));
    }

    @ParameterizedTest
    @ValueSource(strings = {":reversal", ":capture", ":release"})
    void rejectsTransactionWithReservedKeySuffix(String suffix) {
        Transaction transaction = sale("order-1" + suffix);

        assertThatThrownBy(() -> ledger.post(transaction))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key order-1%s ends with %s, which is reserved for transactions the ledger creates"
                        .formatted(suffix, suffix));

        assertThat(ledger.posted("order-1" + suffix)).isEmpty();
        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsHoldWithReservedKeySuffix() {
        fundSeller("600.00");
        Hold hold = new Hold(new IdempotencyKey("payout-1-hold:release"), SELLER, lira("300.00"));

        assertThatThrownBy(() -> ledger.placeHold(hold))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key payout-1-hold:release ends with :release, which is reserved for transactions the ledger creates");

        assertThat(ledger.activeHolds(SELLER)).isEmpty();
        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("600.00"));
    }

    @Test
    void rejectsTransactionWithTooLongKey() {
        Transaction transaction = sale("k".repeat(256));

        assertThatThrownBy(() -> ledger.post(transaction))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key must have at most 255 characters, got 256");

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
    }

    @Test
    void rejectsHoldWithTooLongKey() {
        fundSeller("600.00");
        Hold hold = new Hold(new IdempotencyKey("k".repeat(256)), SELLER, lira("300.00"));

        assertThatThrownBy(() -> ledger.placeHold(hold))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key must have at most 255 characters, got 256");

        assertThat(ledger.activeHolds(SELLER)).isEmpty();
    }

    @Test
    void settlesHoldAndReversesTransactionWithLongestKeys() {
        String longestKey = differentCharacters(255);
        Account longestId = account(longestKey, Side.CREDIT, unlimited());
        ledger.open(longestId);
        fundSeller("600.00");

        ledger.placeHold(new Hold(new IdempotencyKey(longestKey), SELLER, lira("300.00")));
        ledger.captureHold(longestKey, longestId, lira("200.00"));
        String longestPayoutKey = longestKey.substring(1) + "p";
        ledger.post(payout(longestPayoutKey, SELLER_WALLET, "100.00"));
        ledger.reverse(longestPayoutKey);

        assertThat(ledger.balance(longestId)).isEqualTo(lira("200.00"));
        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(lira("400.00"));
    }

    @Test
    void recordsTransactionWithEmojiOnceWhenRetried() {
        Transaction gift = Transaction.builder("sipariş-\uD83C\uDF89")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(SELLER_WALLET, lira("100.00"))
                .description("Doğum günü hediyesi \uD83C\uDF89")
                .build();

        ledger.post(gift);
        ledger.post(gift);

        assertThat(ledger.entries(SELLER_WALLET)).hasSize(1);
        assertThat(ledger.posted(gift.idempotencyKey()).orElseThrow().transaction()).isEqualTo(gift);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0001-01-01", "9999-12-31"})
    void keepsValueDateAtEdgeOfAllowedYears(LocalDate valueDate) {
        Transaction transaction = Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(SELLER_WALLET, lira("100.00"))
                .valueDate(valueDate)
                .build();

        ledger.post(transaction);
        ledger.post(transaction);

        assertThat(ledger.posted("order-1").orElseThrow().valueDate()).isEqualTo(valueDate);
        assertThat(ledger.verifyChain()).isEmpty();
    }

    @Test
    void releasesHoldAfterRejectingTransactionWithItsCaptureKey() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        Transaction lookalike = Transaction.builder("payout-1-hold:capture")
                .debit(BANK, lira("1.00"))
                .credit(CUSTOMER_PAYMENTS, lira("1.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(lookalike))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(ledger.activeHolds(SELLER)).hasSize(1);

        ledger.releaseHold(HOLD_KEY);

        assertThat(ledger.balance(SELLER.held())).isEqualTo(Money.zero(TRY));
        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("600.00"));
    }

    @Test
    void reversesTransactionAfterRejectingTransactionWithItsReversalKey() {
        Transaction lookalike = sale("order-1:reversal");
        assertThatThrownBy(() -> ledger.post(lookalike))
                .isInstanceOf(IllegalArgumentException.class);
        ledger.post(sale("order-1"));

        ledger.reverse("order-1");

        assertThat(ledger.balance(SELLER_WALLET)).isEqualTo(Money.zero(TRY));
        assertThat(ledger.posted("order-1:reversal")).isPresent();
    }

    @Test
    void rejectsPostingToHeldAccount() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        Transaction drainHeld = Transaction.builder("drain-1")
                .debit(SELLER.held(), lira("300.00"))
                .credit(SELLER.available(), lira("300.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(drainHeld))
                .isInstanceOf(HeldAccountPostingException.class);

        assertThat(ledger.balance(SELLER.held())).isEqualTo(lira("300.00"));
    }

    @Test
    void rejectsCapturingIntoHeldAccount() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        Money fullAmount = lira("300.00");

        assertThatThrownBy(() -> ledger.captureHold(HOLD_KEY, SELLER.held(), fullAmount))
                .isInstanceOf(HeldAccountPostingException.class);

        assertThat(ledger.activeHolds(SELLER)).hasSize(1);
    }

    @Test
    void rejectsPostingToHeldAccountOpenedWithOpenHoldable() {
        HoldableAccount newSeller = new HoldableAccount(
                account("seller:43:wallet", Side.CREDIT, nonNegative()),
                account("seller:43:wallet:held", Side.CREDIT, nonNegative()));
        ledger.openHoldable(newSeller);
        Transaction saleIntoHeld = Transaction.builder("order-43")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(newSeller.held(), lira("100.00"))
                .build();

        assertThatThrownBy(() -> ledger.post(saleIntoHeld))
                .isInstanceOf(HeldAccountPostingException.class);
    }

    @Test
    void captureHoldMovesCapturedAmountAndReturnsRemainder() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        ledger.captureHold(HOLD_KEY, BANK, lira("200.00"));

        assertThat(ledger.balance(SELLER.held())).isEqualTo(Money.zero(TRY));
        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("400.00"));
        assertThat(ledger.balance(BANK)).isEqualTo(lira("-200.00"));
    }

    @Test
    void releaseHoldReturnsHeldAmountToAvailableAccount() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));

        ledger.releaseHold(HOLD_KEY);

        assertThat(ledger.balance(SELLER.held())).isEqualTo(Money.zero(TRY));
        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("600.00"));
    }

    @Test
    void ignoresRetryOfSameCapture() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("200.00"));

        ledger.captureHold(HOLD_KEY, BANK, lira("200.00"));

        assertThat(ledger.balance(BANK)).isEqualTo(lira("-200.00"));
    }

    @Test
    void rejectsSecondCaptureWithDifferentAmount() {
        fundSeller("600.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("200.00"));
        Money differentAmount = lira("100.00");

        assertThatThrownBy(() -> ledger.captureHold(HOLD_KEY, BANK, differentAmount))
                .isInstanceOf(HoldAlreadySettledException.class);
    }

    @Test
    void rejectsSettlingUnknownHold() {
        IdempotencyKey unknownHold = new IdempotencyKey("payout-9-hold");

        assertThatThrownBy(() -> ledger.releaseHold(unknownHold))
                .isInstanceOf(TransactionNotFoundException.class)
                .hasMessage("No transaction posted with idempotency key payout-9-hold");
    }

    @Test
    void doesNotRememberHoldThatWasRejected() {
        Hold holdWithoutFunds = new Hold(HOLD_KEY, SELLER, lira("300.00"));
        assertThatThrownBy(() -> ledger.placeHold(holdWithoutFunds))
                .isInstanceOf(InsufficientFundsException.class);

        assertThatThrownBy(() -> ledger.releaseHold(HOLD_KEY))
                .isInstanceOf(TransactionNotFoundException.class);
    }

    @Test
    void activeHoldsListsUnsettledHoldsInPlacementOrder() {
        fundSeller("600.00");
        Hold first = new Hold(HOLD_KEY, SELLER, lira("300.00"));
        Hold second = new Hold(new IdempotencyKey("payout-2-hold"), SELLER, lira("200.00"));
        Hold third = new Hold(new IdempotencyKey("payout-3-hold"), SELLER, lira("100.00"));
        ledger.placeHold(first);
        ledger.placeHold(second);
        ledger.placeHold(third);

        ledger.captureHold(HOLD_KEY, BANK, lira("300.00"));

        assertThat(ledger.activeHolds(SELLER)).containsExactly(second, third);
    }

    @Test
    void activeHoldsIsEmptyWithoutHolds() {
        assertThat(ledger.activeHolds(SELLER)).isEmpty();
    }

    @Test
    void activeHoldsListsHoldPlacedTwiceWithSameKeyOnce() {
        fundSeller("600.00");
        Hold hold = new Hold(HOLD_KEY, SELLER, lira("300.00"));

        ledger.placeHold(hold);
        ledger.placeHold(hold);

        assertThat(ledger.activeHolds(SELLER)).containsExactly(hold);
        assertThat(ledger.balance(SELLER.held())).isEqualTo(lira("300.00"));
    }

    @Test
    void activeHoldsDoesNotListReleasedHoldPlacedAgain() {
        fundSeller("600.00");
        Hold hold = new Hold(HOLD_KEY, SELLER, lira("300.00"));
        ledger.placeHold(hold);
        ledger.releaseHold(HOLD_KEY);

        ledger.placeHold(hold);

        assertThat(ledger.activeHolds(SELLER)).isEmpty();
        assertThat(ledger.balance(SELLER.held())).isEqualTo(Money.zero(TRY));
    }

    @Test
    void activeHoldsListsOnlyHoldsOfGivenAccount() {
        fundSeller("600.00");
        depositToCreditCustomer("200.00");
        Hold sellerHold = new Hold(HOLD_KEY, SELLER, lira("300.00"));
        Hold customerHold = new Hold(new IdempotencyKey("card-1-hold"), CREDIT_CUSTOMER_CARD, lira("50.00"));

        ledger.placeHold(sellerHold);
        ledger.placeHold(customerHold);

        assertThat(ledger.activeHolds(SELLER)).containsExactly(sellerHold);
        assertThat(ledger.activeHolds(CREDIT_CUSTOMER_CARD)).containsExactly(customerHold);
    }

    @Test
    void rejectsClosingAvailableAccountWhileHoldIsActive() {
        fundSeller("300.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        Account available = SELLER.available();

        assertThatThrownBy(() -> ledger.close(available))
                .isInstanceOf(ActiveHoldsException.class)
                .hasMessage("Cannot close account seller:42:wallet while it has active holds");

        assertThat(ledger.status(available)).isEqualTo(AccountStatus.OPEN);
        ledger.releaseHold(HOLD_KEY);
        assertThat(ledger.balance(available)).isEqualTo(lira("300.00"));
    }

    @Test
    void closesAvailableAccountAfterItsHoldIsCaptured() {
        fundSeller("300.00");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("300.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("300.00"));

        ledger.close(SELLER.available());

        assertThat(ledger.status(SELLER.available())).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void closesAvailableAccountAfterAllItsHoldsAreSettled() {
        fundSeller("300.00");
        IdempotencyKey secondHoldKey = new IdempotencyKey("payout-2-hold");
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("200.00")));
        ledger.placeHold(new Hold(secondHoldKey, SELLER, lira("100.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("200.00"));
        ledger.captureHold(secondHoldKey, BANK, lira("100.00"));

        ledger.close(SELLER.available());

        assertThat(ledger.status(SELLER.available())).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void rejectsClosingAvailableAccountWhileOneOfItsHoldsIsActive() {
        fundSeller("300.00");
        Account available = SELLER.available();
        ledger.placeHold(new Hold(HOLD_KEY, SELLER, lira("200.00")));
        ledger.placeHold(new Hold(new IdempotencyKey("payout-2-hold"), SELLER, lira("100.00")));
        ledger.captureHold(HOLD_KEY, BANK, lira("200.00"));

        assertThatThrownBy(() -> ledger.close(available)).isInstanceOf(ActiveHoldsException.class);

        assertThat(ledger.status(available)).isEqualTo(AccountStatus.OPEN);
    }

    @Test
    void rejectsHoldWhenHeldAccountAlreadyHasMoney() {
        fundSeller("600.00");
        ledger.post(Transaction.builder("misplaced-1")
                .debit(CUSTOMER_PAYMENTS, lira("20.00"))
                .credit(SELLER.held(), lira("20.00"))
                .build());
        Hold hold = new Hold(HOLD_KEY, SELLER, lira("300.00"));

        assertThatThrownBy(() -> ledger.placeHold(hold))
                .isInstanceOf(HeldAccountNotEmptyException.class)
                .hasMessage("Held account seller:42:wallet:held must start with a zero balance, got 20.00 TRY");

        assertThat(ledger.activeHolds(SELLER)).isEmpty();
        assertThat(ledger.balance(SELLER.available())).isEqualTo(lira("600.00"));
    }

    @Test
    void rejectsOpeningHoldableAccountWhoseHeldAccountHasMoney() {
        HoldableAccount newSeller = new HoldableAccount(
                account("seller:43:wallet", Side.CREDIT, nonNegative()),
                account("seller:43:wallet:held", Side.CREDIT, nonNegative()));
        ledger.open(newSeller.held());
        ledger.post(Transaction.builder("misplaced-1")
                .debit(CUSTOMER_PAYMENTS, lira("20.00"))
                .credit(newSeller.held(), lira("20.00"))
                .build());

        assertThatThrownBy(() -> ledger.openHoldable(newSeller))
                .isInstanceOf(HeldAccountNotEmptyException.class);

        assertThatThrownBy(() -> ledger.status(newSeller.available()))
                .isInstanceOf(AccountNotOpenException.class);
    }

    @Test
    void opensHoldableAccountAgainWhileItsHoldIsActive() {
        HoldableAccount newSeller = new HoldableAccount(
                account("seller:43:wallet", Side.CREDIT, nonNegative()),
                account("seller:43:wallet:held", Side.CREDIT, nonNegative()));
        ledger.openHoldable(newSeller);
        ledger.post(Transaction.builder("order-43")
                .debit(CUSTOMER_PAYMENTS, lira("100.00"))
                .credit(newSeller.available(), lira("100.00"))
                .build());
        ledger.placeHold(new Hold(HOLD_KEY, newSeller, lira("40.00")));

        ledger.openHoldable(newSeller);

        assertThat(ledger.balance(newSeller.held())).isEqualTo(lira("40.00"));
        assertThat(ledger.activeHolds(newSeller)).hasSize(1);
    }

    @Test
    void openHoldableOpensBothAccounts() {
        HoldableAccount newSeller = new HoldableAccount(
                account("seller:43:wallet", Side.CREDIT, nonNegative()),
                account("seller:43:wallet:held", Side.CREDIT, nonNegative()));

        ledger.openHoldable(newSeller);

        assertThat(ledger.status(newSeller.available())).isEqualTo(AccountStatus.OPEN);
        assertThat(ledger.status(newSeller.held())).isEqualTo(AccountStatus.OPEN);
    }

    @Test
    void openHoldableOpensNothingWhenOneAccountConflicts() {
        Account newWallet = account("seller:43:wallet", Side.CREDIT, nonNegative());
        HoldableAccount conflicting = new HoldableAccount(newWallet, account("commission", Side.CREDIT, nonNegative()));

        assertThatThrownBy(() -> ledger.openHoldable(conflicting))
                .isInstanceOf(AccountDefinitionConflictException.class);

        assertThatThrownBy(() -> ledger.status(newWallet))
                .isInstanceOf(AccountNotOpenException.class);
    }

    @Test
    void rejectsOpeningHoldableAccountWhoseAvailableAccountConflicts() {
        Account newHeldAccount = account("seller:42:wallet:payouts", Side.CREDIT, nonNegative());
        HoldableAccount conflicting = new HoldableAccount(
                account("seller:42:wallet", Side.CREDIT, unlimited()), newHeldAccount);

        assertThatThrownBy(() -> ledger.openHoldable(conflicting))
                .isInstanceOf(AccountDefinitionConflictException.class);

        assertThatThrownBy(() -> ledger.status(newHeldAccount))
                .isInstanceOf(AccountNotOpenException.class);
    }

    @Test
    void rejectsNullHoldKeyForCapture() {
        Money amount = lira("100.00");

        assertThatThrownBy(() -> ledger.captureHold((IdempotencyKey) null, BANK, amount))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("holdKey");
    }

    @Test
    void rejectsReversalThatWouldMakeBalanceNegative() {
        ledger.post(sale("order-1"));
        ledger.post(payout("payout-1", SELLER_WALLET, "900.00"));

        assertThatThrownBy(() -> ledger.reverse(new IdempotencyKey("order-1")))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient available balance in seller:42:wallet: available 0.00 TRY, requested 900.00 TRY");
    }

    private void fundSeller(String amount) {
        ledger.post(Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira(amount))
                .credit(SELLER.available(), lira(amount))
                .build());
    }

    private void depositToCreditCustomer(String amount) {
        ledger.post(Transaction.builder("deposit-1")
                .debit(CUSTOMER_PAYMENTS, lira(amount))
                .credit(CREDIT_CUSTOMER, lira(amount))
                .build());
    }

    private static Transaction payout(String key, Account from, String amount) {
        return Transaction.builder(key)
                .debit(from, lira(amount))
                .credit(BANK, lira(amount))
                .build();
    }

    private static Transaction sale(String orderKey) {
        return Transaction.builder(orderKey)
                .debit(CUSTOMER_PAYMENTS, lira("1000.00"))
                .credit(SELLER_WALLET, lira("900.00"))
                .credit(COMMISSION, lira("100.00"))
                .build();
    }

    private static Transaction refund(String refundKey, String orderKey) {
        return Transaction.builder(refundKey)
                .refundOf(orderKey)
                .debit(SELLER_WALLET, lira("300.00"))
                .credit(CUSTOMER_PAYMENTS, lira("300.00"))
                .build();
    }

    private static Transaction saleToMisspelledWallet() {
        return Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("900.00"))
                .credit(account("seler:42:wallet", Side.CREDIT, nonNegative()), lira("900.00"))
                .build();
    }

    // Each character takes three bytes in UTF-8 and none repeats, so a database cannot shorten the text.
    private static String differentCharacters(int length) {
        return IntStream.range(0, length)
                .mapToObj(index -> Character.toString(0x4E00 + index * 37))
                .collect(Collectors.joining());
    }

    private static Account account(String id, Side normalBalance, BalancePolicy balancePolicy) {
        return new Account(new AccountId(id), TRY, normalBalance, balancePolicy);
    }

    private static Money lira(String amount) {
        return Money.of(amount, TRY);
    }
}
