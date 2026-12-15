package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.money.Money;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Optional;

final class HashChain {

    private static final String ALGORITHM = "SHA-256";
    private static final String ABSENT = "";
    private static final int TYPICAL_CONTENT_LENGTH = 256;
    private static final String TRANSACTION = "transaction";
    private static final String ACCOUNT_OPENED = "account-opened";
    private static final String ACCOUNT_STATUS_CHANGED = "account-status-changed";
    private static final String ACCOUNT_MARKED_HELD = "account-marked-held";
    private static final String UNLIMITED = "unlimited";
    private static final String NON_NEGATIVE = "non-negative";
    private static final String OVERDRAFT = "overdraft";

    private HashChain() {
    }

    static String canonicalOfTransaction(Transaction transaction, Instant recordedAt, LocalDate valueDate) {
        StringBuilder canonical = new StringBuilder(TYPICAL_CONTENT_LENGTH);
        append(canonical, TRANSACTION);
        append(canonical, transaction.idempotencyKey().value());
        append(canonical, recordedAt.toString());
        append(canonical, valueDate.toString());
        append(canonical, transaction.description().orElse(ABSENT));
        append(canonical, transaction.refundOf().map(IdempotencyKey::value).orElse(ABSENT));
        for (Entry entry : transaction.entries()) {
            append(canonical, entry.account().id().value());
            append(canonical, entry.amount());
            append(canonical, entry.side().name());
        }
        return canonical.toString();
    }

    static String canonicalOfOpening(Account account, Instant recordedAt) {
        StringBuilder canonical = new StringBuilder(TYPICAL_CONTENT_LENGTH);
        append(canonical, ACCOUNT_OPENED);
        append(canonical, account.id().value());
        append(canonical, recordedAt.toString());
        append(canonical, account.currency().getCurrencyCode());
        append(canonical, account.normalBalance().name());
        append(canonical, account.balancePolicy());
        return canonical.toString();
    }

    static String canonicalOfStatusChange(AccountId accountId, AccountStatus status, Instant recordedAt) {
        StringBuilder canonical = new StringBuilder(TYPICAL_CONTENT_LENGTH);
        append(canonical, ACCOUNT_STATUS_CHANGED);
        append(canonical, accountId.value());
        append(canonical, recordedAt.toString());
        append(canonical, status.name());
        return canonical.toString();
    }

    static String canonicalOfMarkingHeld(AccountId accountId, Instant recordedAt) {
        StringBuilder canonical = new StringBuilder(TYPICAL_CONTENT_LENGTH);
        append(canonical, ACCOUNT_MARKED_HELD);
        append(canonical, accountId.value());
        append(canonical, recordedAt.toString());
        return canonical.toString();
    }

    static Hash hashOf(Hash previousHash, String canonicalContent) {
        MessageDigest digest = sha256();
        digest.update(previousHash.value().getBytes(StandardCharsets.UTF_8));
        digest.update(canonicalContent.getBytes(StandardCharsets.UTF_8));
        return new Hash(HexFormat.of().formatHex(digest.digest()));
    }

    static Optional<IdempotencyKey> firstBrokenLink(Iterable<PostedTransaction> chain) {
        Hash expectedPrevious = Hash.GENESIS;
        for (PostedTransaction posted : chain) {
            if (!posted.previousHash().equals(expectedPrevious) || !posted.hash().equals(recomputedHashOf(posted))) {
                return Optional.of(posted.transaction().idempotencyKey());
            }
            expectedPrevious = posted.hash();
        }
        return Optional.empty();
    }

    private static Hash recomputedHashOf(PostedTransaction posted) {
        return hashOf(posted.previousHash(),
                canonicalOfTransaction(posted.transaction(), posted.recordedAt(), posted.valueDate()));
    }

    private static void append(StringBuilder canonical, String value) {
        canonical.append(value.length()).append(':').append(value);
    }

    private static void append(StringBuilder canonical, Money money) {
        append(canonical, money.amount().toPlainString());
        append(canonical, money.currency().getCurrencyCode());
    }

    private static void append(StringBuilder canonical, BalancePolicy policy) {
        switch (policy) {
            case BalancePolicy.Unlimited unlimited -> append(canonical, UNLIMITED);
            case BalancePolicy.NonNegative nonNegative -> append(canonical, NON_NEGATIVE);
            case BalancePolicy.Overdraft overdraft -> {
                append(canonical, OVERDRAFT);
                append(canonical, overdraft.limit());
            }
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available on this JVM", e);
        }
    }
}
