package dev.kaantopcu.kasa.core.account;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountIdTest {

    @Test
    void createsAccountIdFromValue() {
        AccountId id = new AccountId("seller-42-wallet");

        assertThat(id.value()).isEqualTo("seller-42-wallet");
    }

    @Test
    void rejectsNullValue() {
        assertThatThrownBy(() -> new AccountId(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value");
    }

    @Test
    void rejectsEmptyValue() {
        assertThatThrownBy(() -> new AccountId(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account id must not be blank");
    }

    @Test
    void rejectsWhiteSpaceOnlyValue() {
        assertThatThrownBy(() -> new AccountId(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account id must not be blank");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("textThatCannotBeStored")
    void rejectsTextThatCannotBeStored(String problem, String value, String place) {
        assertThatThrownBy(() -> new AccountId(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account id must not contain NUL or half of a surrogate pair, got " + place);
    }

    static Stream<Arguments> textThatCannotBeStored() {
        return Stream.of(
                Arguments.of("first half of an emoji at the end", "seller-\uD83C", "U+D83C at index 7"),
                Arguments.of("second half of an emoji at the start", "\uDF89-seller", "U+DF89 at index 0"),
                Arguments.of("half of an emoji after a whole one", "\uD83C\uDF89\uD83C!", "U+D83C at index 2"),
                Arguments.of("NUL", "seller\0", "U+0000 at index 6"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"satıcı:ığüşöç", "seller:\uD83C\uDF89", "売り手:1"})
    void acceptsTextInAnyLanguageAndWholeEmoji(String value) {
        assertThat(new AccountId(value).value()).isEqualTo(value);
    }

    @Test
    void acceptsIdWithMostCharacters() {
        String longest = "a".repeat(255);

        assertThat(new AccountId(longest).value()).isEqualTo(longest);
    }

    @Test
    void rejectsIdWithTooManyCharacters() {
        String tooLong = "a".repeat(256);

        assertThatThrownBy(() -> new AccountId(tooLong))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account id must have at most 255 characters, got 256");
    }

    @Test
    void treatsIdsWithSameValueAsEqual() {
        assertThat(new AccountId("seller-42-wallet"))
                .isEqualTo(new AccountId("seller-42-wallet"));
    }

    @ParameterizedTest
    @ValueSource(strings = {":seller", "seller:", "seller::wallet", "seller: :wallet"})
    void rejectsIdWithBlankSegment(String value) {
        assertThatThrownBy(() -> new AccountId(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Account id must not contain blank segments, got %s".formatted(value));
    }

    @ParameterizedTest
    @CsvSource({
            "seller:42:wallet, seller:42",
            "seller:42:wallet, seller",
            "seller:42:wallet, seller:42:wallet",
            "seller-42-wallet, seller-42-wallet"
    })
    void isWithinBranchThatMatchesItsLeadingSegments(String id, String branch) {
        assertThat(new AccountId(id).isWithin(new AccountId(branch))).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "seller:42, seller:4",
            "seller:42, seller:42:wallet",
            "seller:42:wallet, seller:43",
            "seller:42:wallet, buyer:42",
            "seller-42-wallet, seller"
    })
    void isNotWithinBranchThatDiffersInAnySegment(String id, String branch) {
        assertThat(new AccountId(id).isWithin(new AccountId(branch))).isFalse();
    }

    @Test
    void rejectsNullBranch() {
        AccountId id = new AccountId("seller:42:wallet");

        assertThatThrownBy(() -> id.isWithin(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("branch");
    }

    @ParameterizedTest
    @CsvSource({
            "seller:42:wallet, seller:42",
            "seller:42, seller",
            "seller-42:wallet:held, seller-42:wallet"
    })
    void returnsBranchItSitsDirectlyUnder(String id, String parent) {
        assertThat(new AccountId(id).parent()).contains(new AccountId(parent));
    }

    @Test
    void hasNoParentWithSingleSegment() {
        assertThat(new AccountId("seller-42-wallet").parent()).isEmpty();
    }

    @Test
    void isWithinItsParent() {
        AccountId id = new AccountId("seller:42:wallet");

        assertThat(id.isWithin(id.parent().orElseThrow())).isTrue();
    }
}
