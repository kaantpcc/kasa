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
        append(canonical, transaction.valueDate().map(LocalDate::toString).orElse(ABSENT));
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

    static Optional<BrokenRecord> firstBrokenLink(Iterable<? extends ChainRecord> chain) {
        Hash expectedPrevious = Hash.GENESIS;
        long position = 1;
        for (ChainRecord chainRecord : chain) {
            if (!chainRecord.previousHash().equals(expectedPrevious) || !chainRecord.hash().equals(recomputedHashOf(chainRecord))) {
                return Optional.of(new BrokenRecord(position, BrokenRecord.Reason.HASH_MISMATCH));
            }
            expectedPrevious = chainRecord.hash();
            position++;
        }
        return Optional.empty();
    }

    private static Hash recomputedHashOf(ChainRecord chainRecord) {
        return hashOf(chainRecord.previousHash(), canonicalOf(chainRecord));
    }

    private static String canonicalOf(ChainRecord chainRecord) {
        return switch (chainRecord) {
            case PostedTransaction posted ->
                    canonicalOfTransaction(posted.transaction(), posted.recordedAt(), posted.valueDate());
            case AccountOpened opened -> canonicalOfOpening(opened.account(), opened.recordedAt());
            case AccountStatusChanged changed ->
                    canonicalOfStatusChange(changed.accountId(), changed.status(), changed.recordedAt());
            case AccountMarkedHeld marked -> canonicalOfMarkingHeld(marked.accountId(), marked.recordedAt());
        };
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
