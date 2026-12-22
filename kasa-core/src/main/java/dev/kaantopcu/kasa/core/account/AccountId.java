package dev.kaantopcu.kasa.core.account;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The unique id of an account.
 *
 * <p>Ids may be split into segments with {@code ':'} to build a hierarchy, for example
 * {@code "seller:42:wallet"} and {@code "seller:42:held"} both sit under {@code "seller:42"}.
 * The ledger can then sum a whole branch with
 * {@link dev.kaantopcu.kasa.core.ledger.LedgerReader#balanceUnder(AccountId)}.
 *
 * @param value the id text; at most 255 characters, not blank, and without blank segments, NUL characters and halves of
 *              surrogate pairs
 */
public record AccountId(String value) {

    private static final String SEGMENT_SEPARATOR = ":";
    private static final int KEEP_EMPTY_SEGMENTS = -1;
    private static final int MAX_LENGTH = 255;
    private static final char NUL = '\0';

    /**
     * Creates an account id.
     *
     * @param value the id text, such as {@code "seller:42:wallet"}
     * @throws IllegalArgumentException if {@code value} is blank, is longer than 255 characters, has a blank segment,
     *                                  such as {@code "seller::wallet"}, or contains a NUL character or half of a
     *                                  surrogate pair, such as an emoji that was cut in two
     */
    public AccountId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("Account id must not be blank");
        }
        requireNotTooLong(value);
        requireStorable(value);
        requireNoBlankSegments(value);
    }

    /**
     * Tells whether this id is the given branch or sits under it.
     *
     * <p>Segments are compared whole: {@code "seller:42:wallet"} is within {@code "seller:42"} and
     * {@code "seller"}, but not within {@code "seller:4"}.
     *
     * @param branch the branch to check against
     * @return {@code true} if this id equals {@code branch} or starts with all of its segments
     */
    public boolean isWithin(AccountId branch) {
        Objects.requireNonNull(branch, "branch");
        List<String> ownSegments = segmentsOf(value);
        List<String> branchSegments = segmentsOf(branch.value());
        return ownSegments.size() >= branchSegments.size()
                && ownSegments.subList(0, branchSegments.size()).equals(branchSegments);
    }

    /**
     * Returns the branch this id sits directly under.
     *
     * <p>For example, the parent of {@code "seller:42:wallet"} is {@code "seller:42"}, whose parent is
     * {@code "seller"}, which has no parent.
     *
     * @return the parent id, or empty if this id has a single segment
     */
    public Optional<AccountId> parent() {
        int lastSeparator = value.lastIndexOf(SEGMENT_SEPARATOR);
        if (lastSeparator < 0) {
            return Optional.empty();
        }
        return Optional.of(new AccountId(value.substring(0, lastSeparator)));
    }

    private static void requireNotTooLong(String value) {
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "Account id must have at most %d characters, got %d".formatted(MAX_LENGTH, value.length()));
        }
    }

    // PostgreSQL rejects NUL and replaces half of a surrogate pair with '?', which would make two ids the same.
    private static void requireStorable(String value) {
        for (int index = 0; index < value.length(); index += Character.charCount(value.codePointAt(index))) {
            int codePoint = value.codePointAt(index);
            if (codePoint == NUL || Character.getType(codePoint) == Character.SURROGATE) {
                throw new IllegalArgumentException("Account id must not contain NUL or half of a surrogate pair, got U+%04X at index %d"
                        .formatted(codePoint, index));
            }
        }
    }

    private static void requireNoBlankSegments(String value) {
        for (String segment : segmentsOf(value)) {
            if (segment.isBlank()) {
                throw new IllegalArgumentException("Account id must not contain blank segments, got %s".formatted(value));
            }
        }
    }

    private static List<String> segmentsOf(String value) {
        return List.of(value.split(SEGMENT_SEPARATOR, KEEP_EMPTY_SEGMENTS));
    }
}
