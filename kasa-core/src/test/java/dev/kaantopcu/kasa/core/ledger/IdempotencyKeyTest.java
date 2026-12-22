package dev.kaantopcu.kasa.core.ledger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyKeyTest {

    @Test
    void createsIdempotencyKeyFromValue() {
        IdempotencyKey key = new IdempotencyKey("order-123");

        assertThat(key.value()).isEqualTo("order-123");
    }

    @Test
    void rejectsNullValue() {
        assertThatThrownBy(() -> new IdempotencyKey(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value");
    }

    @Test
    void rejectsEmptyValue() {
        assertThatThrownBy(() -> new IdempotencyKey(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key must not be blank");
    }

    @Test
    void rejectsWhiteSpaceOnlyValue() {
        assertThatThrownBy(() -> new IdempotencyKey(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key must not be blank");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("textThatCannotBeStored")
    void rejectsTextThatCannotBeStored(String problem, String value, String place) {
        assertThatThrownBy(() -> new IdempotencyKey(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key must not contain NUL or half of a surrogate pair, got " + place);
    }

    static Stream<Arguments> textThatCannotBeStored() {
        return Stream.of(
                Arguments.of("first half of an emoji at the end", "order-\uD83C", "U+D83C at index 6"),
                Arguments.of("second half of an emoji at the start", "\uDF89-order", "U+DF89 at index 0"),
                Arguments.of("half of an emoji after a whole one", "\uD83C\uDF89\uD83C!", "U+D83C at index 2"),
                Arguments.of("NUL", "order\0", "U+0000 at index 5"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sipariş-ığüşöç", "order-\uD83C\uDF89", "注文-1"})
    void acceptsTextInAnyLanguageAndWholeEmoji(String value) {
        assertThat(new IdempotencyKey(value).value()).isEqualTo(value);
    }

    @Test
    void acceptsKeyWithMostCharacters() {
        IdempotencyKey key = new IdempotencyKey("k".repeat(255));

        assertThatCode(key::requireValidForNewRecord).doesNotThrowAnyException();
    }

    @Test
    void rejectsKeyWithTooManyCharacters() {
        IdempotencyKey key = new IdempotencyKey("k".repeat(256));

        assertThatThrownBy(key::requireValidForNewRecord)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key must have at most 255 characters, got 256");
    }

    @Test
    void treatsKeysWithSameValueAsEqual() {
        assertThat(new IdempotencyKey("order-123"))
                .isEqualTo(new IdempotencyKey("order-123"));
    }

    @Test
    void addsSuffixToItsValue() {
        IdempotencyKey key = new IdempotencyKey("order-123");

        assertThat(key.withSuffix(IdempotencyKey.REVERSAL_SUFFIX)).isEqualTo(new IdempotencyKey("order-123:reversal"));
    }

    @ParameterizedTest
    @ValueSource(strings = {":reversal", ":capture", ":release"})
    void rejectsKeyEndingWithReservedSuffix(String suffix) {
        IdempotencyKey key = new IdempotencyKey("order-123" + suffix);

        assertThatThrownBy(key::requireValidForNewRecord)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Idempotency key order-123%s ends with %s, which is reserved for transactions the ledger creates"
                        .formatted(suffix, suffix));
    }

    @Test
    void rejectsReversingKeyOfReversal() {
        IdempotencyKey key = new IdempotencyKey("order-123:reversal");

        assertThatThrownBy(key::requireNotReversal)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Transaction order-123:reversal is a reversal and cannot be reversed; post the original again with a new key");
    }

    @ParameterizedTest
    @ValueSource(strings = {"order-123", "payout-7:capture", "payout-7:release"})
    void allowsReversingKeyThatIsNotReversal(String value) {
        IdempotencyKey key = new IdempotencyKey(value);

        assertThatCode(key::requireNotReversal).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"order:capture:2", "payout-7:Capture", "payout-7-release", "reversal", "order-123:reversals"})
    void acceptsKeyThatOnlyResemblesReservedSuffix(String value) {
        IdempotencyKey key = new IdempotencyKey(value);

        assertThatCode(key::requireValidForNewRecord).doesNotThrowAnyException();
    }
}
