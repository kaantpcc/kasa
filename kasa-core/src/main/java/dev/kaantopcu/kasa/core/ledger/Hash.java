package dev.kaantopcu.kasa.core.ledger;

import java.util.Objects;

/**
 * A SHA-256 hash in the ledger's audit chain, as 64 lowercase hexadecimal characters.
 *
 * <p>Each posted transaction's hash covers its content and the hash of the transaction before it, so
 * changing any recorded transaction breaks every link after it. See {@link LedgerReader#verifyChain()}.
 *
 * @param value the 64 lowercase hexadecimal characters
 */
public record Hash(String value) {

    private static final int SHA_256_HEX_LENGTH = 64;

    /**
     * The hash that comes before the first transaction: 64 zeros.
     */
    public static final Hash GENESIS = new Hash("0".repeat(SHA_256_HEX_LENGTH));

    /**
     * Creates a hash from its hexadecimal text.
     *
     * @param value the 64 lowercase hexadecimal characters
     * @throws IllegalArgumentException if {@code value} is not 64 lowercase hexadecimal characters
     */
    public Hash {
        Objects.requireNonNull(value, "value");
        if (!isSha256Hex(value)) {
            throw new IllegalArgumentException("Hash must be 64 lowercase hex characters, got %s".formatted(value));
        }
    }

    // A loop instead of a regular expression, because every posted transaction creates a hash.
    private static boolean isSha256Hex(String value) {
        if (value.length() != SHA_256_HEX_LENGTH) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            if (!isLowercaseHexDigit(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isLowercaseHexDigit(char character) {
        return (character >= '0' && character <= '9') || (character >= 'a' && character <= 'f');
    }
}
