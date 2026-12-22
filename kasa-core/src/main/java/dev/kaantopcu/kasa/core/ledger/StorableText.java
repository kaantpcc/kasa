package dev.kaantopcu.kasa.core.ledger;

final class StorableText {

    private static final char NUL = '\0';

    private StorableText() {
    }

    // PostgreSQL rejects NUL and replaces half of a surrogate pair with '?', so a retry would no longer match.
    static void require(String name, String text) {
        for (int index = 0; index < text.length(); index += Character.charCount(text.codePointAt(index))) {
            int codePoint = text.codePointAt(index);
            if (codePoint == NUL || Character.getType(codePoint) == Character.SURROGATE) {
                throw new IllegalArgumentException("%s must not contain NUL or half of a surrogate pair, got U+%04X at index %d"
                        .formatted(name, codePoint, index));
            }
        }
    }
}
