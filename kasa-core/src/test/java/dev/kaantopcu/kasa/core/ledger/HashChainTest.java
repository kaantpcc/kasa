package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class HashChainTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Currency USD = Currency.getInstance("USD");
    private static final Account CUSTOMER_PAYMENTS = account("customer-payments", Side.DEBIT);
    private static final Account SELLER_WALLET = account("seller:42:wallet", Side.CREDIT);
    private static final Account OTHER_SELLER_WALLET = account("seller:43:wallet", Side.CREDIT);
    private static final Instant RECORDED_AT = Instant.parse("2026-11-16T09:00:00Z");
    private static final LocalDate VALUE_DATE = LocalDate.of(2026, 11, 16);

    @Test
    void hashesPreviousHashFollowedByContentWithSha256() {
        Hash hash = HashChain.hashOf(Hash.GENESIS, "3:abc");

        assertThat(hash.value()).isEqualTo("8c65749a5e52eec4b8ca15d73063548a994136940305047c04bd4eaa303fd68a");
    }

    @Test
    void keepsContentFormatThatStoredHashesWereComputedFrom() {
        Transaction refund = linkedRefund("Damaged item", "order-1");

        assertThat(canonicalOf(refund)).isEqualTo("11:transaction" + "8:refund-1" + "20:2026-11-16T09:00:00Z"
                + "10:2026-11-16" + "0:"
                + "12:Damaged item" + "7:order-1"
                + "16:seller:42:wallet" + "6:100.00" + "3:TRY" + "5:DEBIT"
                + "17:customer-payments" + "6:100.00" + "3:TRY" + "6:CREDIT");
    }

    @Test
    void keepsContentFormatOfAccountOpening() {
        Account overdrawn = new Account(new AccountId("seller:42:wallet"), TRY, Side.CREDIT,
                BalancePolicy.overdraft(lira("500.00")));

        assertThat(HashChain.canonicalOfOpening(overdrawn, RECORDED_AT)).isEqualTo("14:account-opened"
                + "16:seller:42:wallet" + "20:2026-11-16T09:00:00Z" + "3:TRY" + "6:CREDIT"
                + "9:overdraft" + "6:500.00" + "3:TRY");
    }

    @Test
    void keepsContentFormatOfStatusChange() {
        assertThat(HashChain.canonicalOfStatusChange(SELLER_WALLET.id(), AccountStatus.FROZEN, RECORDED_AT))
                .isEqualTo("22:account-status-changed" + "16:seller:42:wallet" + "20:2026-11-16T09:00:00Z" + "6:FROZEN");
    }

    @Test
    void keepsContentFormatOfMarkingHeld() {
        assertThat(HashChain.canonicalOfMarkingHeld(SELLER_WALLET.id(), RECORDED_AT))
                .isEqualTo("19:account-marked-held" + "16:seller:42:wallet" + "20:2026-11-16T09:00:00Z");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("balancePolicies")
    void writesBalancePolicyIntoOpening(String expectedPolicy, BalancePolicy policy) {
        Account account = new Account(SELLER_WALLET.id(), TRY, Side.CREDIT, policy);

        assertThat(HashChain.canonicalOfOpening(account, RECORDED_AT)).endsWith("6:CREDIT" + expectedPolicy);
    }

    static Stream<Arguments> balancePolicies() {
        return Stream.of(
                Arguments.of("9:unlimited", BalancePolicy.unlimited()),
                Arguments.of("12:non-negative", BalancePolicy.nonNegative()),
                Arguments.of("9:overdraft" + "6:100.00" + "3:TRY", BalancePolicy.overdraft(lira("100.00"))));
    }

    @Test
    void givesSameHashForSameContent() {
        String content = HashChain.canonicalOfTransaction(sale("order-1", "900.00"), RECORDED_AT, VALUE_DATE);

        assertThat(HashChain.hashOf(Hash.GENESIS, content)).isEqualTo(HashChain.hashOf(Hash.GENESIS, content));
    }

    @Test
    void changesHashWhenOneCentChanges() {
        String original = HashChain.canonicalOfTransaction(sale("order-1", "900.00"), RECORDED_AT, VALUE_DATE);
        String changed = HashChain.canonicalOfTransaction(sale("order-1", "900.01"), RECORDED_AT, VALUE_DATE);

        assertThat(HashChain.hashOf(Hash.GENESIS, changed)).isNotEqualTo(HashChain.hashOf(Hash.GENESIS, original));
    }

    @Test
    void changesHashWhenPreviousHashChanges() {
        String content = HashChain.canonicalOfTransaction(sale("order-1", "900.00"), RECORDED_AT, VALUE_DATE);
        Hash otherPrevious = HashChain.hashOf(Hash.GENESIS, "3:abc");

        assertThat(HashChain.hashOf(otherPrevious, content)).isNotEqualTo(HashChain.hashOf(Hash.GENESIS, content));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contentWithOneChangedField")
    void changesCanonicalContentWhenAnyHashedFieldChanges(String changedField, String changedContent) {
        String original = canonicalOf(sale("order-1", "900.00"));

        assertThat(changedContent).isNotEqualTo(original);
    }

    static Stream<Arguments> contentWithOneChangedField() {
        Transaction sale = sale("order-1", "900.00");
        return Stream.of(
                Arguments.of("idempotency key", canonicalOf(sale("order-2", "900.00"))),
                Arguments.of("recorded at", HashChain.canonicalOfTransaction(sale, RECORDED_AT.plusSeconds(1), VALUE_DATE)),
                Arguments.of("value date", HashChain.canonicalOfTransaction(sale, RECORDED_AT, VALUE_DATE.plusDays(1))),
                Arguments.of("requested value date", canonicalOf(saleBuilder().valueDate(VALUE_DATE).build())),
                Arguments.of("description", canonicalOf(saleBuilder().description("Order 1").build())),
                Arguments.of("refund link", canonicalOf(saleBuilder().refundOf("order-0").build())),
                Arguments.of("account", canonicalOf(Transaction.builder("order-1")
                        .debit(CUSTOMER_PAYMENTS, lira("900.00"))
                        .credit(OTHER_SELLER_WALLET, lira("900.00"))
                        .build())),
                Arguments.of("currency", canonicalOf(dollarSale())),
                Arguments.of("side", canonicalOf(Transaction.builder("order-1")
                        .credit(CUSTOMER_PAYMENTS, lira("900.00"))
                        .debit(SELLER_WALLET, lira("900.00"))
                        .build())));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("accountContentWithOneChangedField")
    void changesAccountContentWhenAnyHashedFieldChanges(String changedField, String original, String changed) {
        assertThat(changed).isNotEqualTo(original);
    }

    static Stream<Arguments> accountContentWithOneChangedField() {
        String opening = HashChain.canonicalOfOpening(SELLER_WALLET, RECORDED_AT);
        String statusChange = HashChain.canonicalOfStatusChange(SELLER_WALLET.id(), AccountStatus.FROZEN, RECORDED_AT);
        String markingHeld = HashChain.canonicalOfMarkingHeld(SELLER_WALLET.id(), RECORDED_AT);
        Instant later = RECORDED_AT.plusSeconds(1);
        return Stream.of(
                Arguments.of("opened account", opening, HashChain.canonicalOfOpening(OTHER_SELLER_WALLET, RECORDED_AT)),
                Arguments.of("opening time", opening, HashChain.canonicalOfOpening(SELLER_WALLET, later)),
                Arguments.of("currency", opening, HashChain.canonicalOfOpening(
                        new Account(SELLER_WALLET.id(), USD, Side.CREDIT, BalancePolicy.unlimited()), RECORDED_AT)),
                Arguments.of("normal balance", opening, HashChain.canonicalOfOpening(
                        new Account(SELLER_WALLET.id(), TRY, Side.DEBIT, BalancePolicy.unlimited()), RECORDED_AT)),
                Arguments.of("overdraft limit",
                        HashChain.canonicalOfOpening(overdrawnWallet("100.00"), RECORDED_AT),
                        HashChain.canonicalOfOpening(overdrawnWallet("100.01"), RECORDED_AT)),
                Arguments.of("status", statusChange,
                        HashChain.canonicalOfStatusChange(SELLER_WALLET.id(), AccountStatus.CLOSED, RECORDED_AT)),
                Arguments.of("status change account", statusChange,
                        HashChain.canonicalOfStatusChange(OTHER_SELLER_WALLET.id(), AccountStatus.FROZEN, RECORDED_AT)),
                Arguments.of("status change time", statusChange,
                        HashChain.canonicalOfStatusChange(SELLER_WALLET.id(), AccountStatus.FROZEN, later)),
                Arguments.of("held account", markingHeld, HashChain.canonicalOfMarkingHeld(OTHER_SELLER_WALLET.id(), RECORDED_AT)),
                Arguments.of("marking time", markingHeld, HashChain.canonicalOfMarkingHeld(SELLER_WALLET.id(), later)));
    }

    @Test
    void lengthPrefixesKeepNeighbouringValuesApart() {
        Transaction descriptionAbRefundOfC = linkedRefund("ab", "c");
        Transaction descriptionARefundOfBc = linkedRefund("a", "bc");

        assertThat(HashChain.canonicalOfTransaction(descriptionAbRefundOfC, RECORDED_AT, VALUE_DATE))
                .isNotEqualTo(HashChain.canonicalOfTransaction(descriptionARefundOfBc, RECORDED_AT, VALUE_DATE));
    }

    @Test
    void findsNoBrokenLinkInIntactChain() {
        List<PostedTransaction> chain = chainOf(sale("order-1", "900.00"), sale("order-2", "100.00"), sale("order-3", "50.00"));

        assertThat(HashChain.firstBrokenLink(chain)).isEmpty();
    }

    @Test
    void findsTransactionWhoseContentWasChanged() {
        List<PostedTransaction> chain = chainOf(sale("order-1", "900.00"), sale("order-2", "100.00"), sale("order-3", "50.00"));
        PostedTransaction original = chain.get(1);
        PostedTransaction tampered = new PostedTransaction(sale("order-2", "9000.00"), original.recordedAt(),
                original.valueDate(), original.previousHash(), original.hash());

        List<PostedTransaction> tamperedChain = List.of(chain.get(0), tampered, chain.get(2));

        assertThat(HashChain.firstBrokenLink(tamperedChain)).contains(mismatchAt(2));
    }

    @Test
    void findsNextTransactionWhenChangedOneAlsoGotANewHash() {
        List<PostedTransaction> chain = chainOf(sale("order-1", "900.00"), sale("order-2", "100.00"), sale("order-3", "50.00"));
        PostedTransaction original = chain.get(1);
        Transaction changedSale = sale("order-2", "9000.00");
        Hash recomputed = HashChain.hashOf(original.previousHash(), HashChain.canonicalOfTransaction(changedSale, RECORDED_AT, VALUE_DATE));
        PostedTransaction rehashed = new PostedTransaction(changedSale, RECORDED_AT, VALUE_DATE, original.previousHash(), recomputed);

        List<PostedTransaction> tamperedChain = List.of(chain.get(0), rehashed, chain.get(2));

        assertThat(HashChain.firstBrokenLink(tamperedChain)).contains(mismatchAt(3));
    }

    @Test
    void findsFirstTransactionWhenChainDoesNotStartFromGenesis() {
        Transaction sale = sale("order-1", "900.00");
        Hash notGenesis = HashChain.hashOf(Hash.GENESIS, "3:abc");
        Hash hash = HashChain.hashOf(notGenesis, HashChain.canonicalOfTransaction(sale, RECORDED_AT, VALUE_DATE));
        PostedTransaction first = new PostedTransaction(sale, RECORDED_AT, VALUE_DATE, notGenesis, hash);

        assertThat(HashChain.firstBrokenLink(List.of(first))).contains(mismatchAt(1));
    }

    @Test
    void findsNoBrokenLinkInChainOfEveryKind() {
        assertThat(HashChain.firstBrokenLink(chainOfEveryKind())).isEmpty();
    }

    @Test
    void findsOpeningWhoseBalancePolicyWasChanged() {
        List<ChainRecord> chain = new ArrayList<>(chainOfEveryKind());
        AccountOpened original = (AccountOpened) chain.get(0);
        AccountOpened tampered = new AccountOpened(overdrawnWallet("1000000.00"), original.recordedAt(),
                original.previousHash(), original.hash());
        chain.set(0, tampered);

        assertThat(HashChain.firstBrokenLink(chain)).contains(mismatchAt(1));
    }

    @Test
    void findsMarkingHeldMovedToAnotherAccount() {
        List<ChainRecord> chain = new ArrayList<>(chainOfEveryKind());
        AccountMarkedHeld original = (AccountMarkedHeld) chain.get(1);
        AccountMarkedHeld tampered = new AccountMarkedHeld(OTHER_SELLER_WALLET.id(), original.recordedAt(),
                original.previousHash(), original.hash());
        chain.set(1, tampered);

        assertThat(HashChain.firstBrokenLink(chain)).contains(mismatchAt(2));
    }

    @Test
    void findsStatusChangeWhoseStatusWasChanged() {
        List<ChainRecord> chain = new ArrayList<>(chainOfEveryKind());
        AccountStatusChanged original = (AccountStatusChanged) chain.get(2);
        AccountStatusChanged tampered = new AccountStatusChanged(original.accountId(), AccountStatus.OPEN,
                original.recordedAt(), original.previousHash(), original.hash());
        chain.set(2, tampered);

        assertThat(HashChain.firstBrokenLink(chain)).contains(mismatchAt(3));
    }

    @Test
    void findsPlaceWhereRecordWasRemoved() {
        List<ChainRecord> chain = new ArrayList<>(chainOfEveryKind());
        chain.remove(2);

        assertThat(HashChain.firstBrokenLink(chain)).contains(mismatchAt(3));
    }

    @Test
    void findsNoBrokenLinkInEmptyChain() {
        assertThat(HashChain.firstBrokenLink(List.of())).isEmpty();
    }

    private static BrokenRecord mismatchAt(long position) {
        return new BrokenRecord(position, BrokenRecord.Reason.HASH_MISMATCH);
    }

    private static List<PostedTransaction> chainOf(Transaction... transactions) {
        Hash previous = Hash.GENESIS;
        List<PostedTransaction> chain = new ArrayList<>();
        for (Transaction transaction : transactions) {
            Hash hash = HashChain.hashOf(previous, HashChain.canonicalOfTransaction(transaction, RECORDED_AT, VALUE_DATE));
            chain.add(new PostedTransaction(transaction, RECORDED_AT, VALUE_DATE, previous, hash));
            previous = hash;
        }
        return chain;
    }

    private static List<ChainRecord> chainOfEveryKind() {
        Hash openedHash = HashChain.hashOf(Hash.GENESIS, HashChain.canonicalOfOpening(SELLER_WALLET, RECORDED_AT));
        AccountOpened opened = new AccountOpened(SELLER_WALLET, RECORDED_AT, Hash.GENESIS, openedHash);
        Hash markedHash = HashChain.hashOf(openedHash, HashChain.canonicalOfMarkingHeld(SELLER_WALLET.id(), RECORDED_AT));
        AccountMarkedHeld marked = new AccountMarkedHeld(SELLER_WALLET.id(), RECORDED_AT, openedHash, markedHash);
        Hash frozenHash = HashChain.hashOf(markedHash,
                HashChain.canonicalOfStatusChange(SELLER_WALLET.id(), AccountStatus.FROZEN, RECORDED_AT));
        AccountStatusChanged frozen = new AccountStatusChanged(SELLER_WALLET.id(), AccountStatus.FROZEN, RECORDED_AT,
                markedHash, frozenHash);
        Transaction sale = sale("order-1", "900.00");
        Hash saleHash = HashChain.hashOf(frozenHash, canonicalOf(sale));
        PostedTransaction posted = new PostedTransaction(sale, RECORDED_AT, VALUE_DATE, frozenHash, saleHash);
        return List.of(opened, marked, frozen, posted);
    }

    private static Transaction sale(String key, String amount) {
        return Transaction.builder(key)
                .debit(CUSTOMER_PAYMENTS, lira(amount))
                .credit(SELLER_WALLET, lira(amount))
                .build();
    }

    private static Transaction.Builder saleBuilder() {
        return Transaction.builder("order-1")
                .debit(CUSTOMER_PAYMENTS, lira("900.00"))
                .credit(SELLER_WALLET, lira("900.00"));
    }

    private static Transaction dollarSale() {
        Money dollars = Money.of("900.00", USD);
        return Transaction.builder("order-1")
                .debit(new Account(CUSTOMER_PAYMENTS.id(), USD, Side.DEBIT, BalancePolicy.unlimited()), dollars)
                .credit(new Account(SELLER_WALLET.id(), USD, Side.CREDIT, BalancePolicy.unlimited()), dollars)
                .build();
    }

    private static String canonicalOf(Transaction transaction) {
        return HashChain.canonicalOfTransaction(transaction, RECORDED_AT, VALUE_DATE);
    }

    private static Transaction linkedRefund(String description, String originalKey) {
        return Transaction.builder("refund-1")
                .refundOf(originalKey)
                .debit(SELLER_WALLET, lira("100.00"))
                .credit(CUSTOMER_PAYMENTS, lira("100.00"))
                .description(description)
                .build();
    }

    private static Account overdrawnWallet(String limit) {
        return new Account(SELLER_WALLET.id(), TRY, Side.CREDIT, BalancePolicy.overdraft(lira(limit)));
    }

    private static Money lira(String amount) {
        return Money.of(amount, TRY);
    }

    private static Account account(String id, Side normalBalance) {
        return new Account(new AccountId(id), TRY, normalBalance, BalancePolicy.unlimited());
    }
}
