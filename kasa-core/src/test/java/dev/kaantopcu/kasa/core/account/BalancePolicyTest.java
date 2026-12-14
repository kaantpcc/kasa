package dev.kaantopcu.kasa.core.account;

import dev.kaantopcu.kasa.core.money.CurrencyMismatchException;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Currency;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BalancePolicyTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Currency USD = Currency.getInstance("USD");

    @Test
    void createsOverdraftWithPositiveLimit() {
        BalancePolicy.Overdraft overdraft = new BalancePolicy.Overdraft(Money.of("5000.00", TRY));

        assertThat(overdraft.limit()).isEqualTo(Money.of("5000.00", TRY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "-100.00"})
    void rejectsOverdraftLimitThatIsNotPositive(String limit) {
        assertThatThrownBy(() -> BalancePolicy.overdraft(Money.of(limit, TRY)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Overdraft limit must be positive, got %s TRY".formatted(limit));
    }

    @Test
    void rejectsNullOverdraftLimit() {
        assertThatThrownBy(() -> BalancePolicy.overdraft(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("limit");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-100.00", "0.00", "900.00"})
    void unlimitedPolicySetsNoSpendingLimit(String balance) {
        assertThat(BalancePolicy.unlimited().spendable(Money.of(balance, TRY))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "0.01", "900.00"})
    void nonNegativePolicyLetsTheWholeBalanceBeSpent(String balance) {
        assertThat(BalancePolicy.nonNegative().spendable(Money.of(balance, TRY)))
                .contains(Money.of(balance, TRY));
    }

    @ParameterizedTest
    @CsvSource({
            "900.00, 1100.00",
            "0.00, 200.00",
            "-50.00, 150.00",
            "-200.00, 0.00"
    })
    void overdraftPolicyAddsItsLimitToTheBalance(String balance, String spendable) {
        BalancePolicy overdraft = BalancePolicy.overdraft(Money.of("200.00", TRY));

        assertThat(overdraft.spendable(Money.of(balance, TRY))).contains(Money.of(spendable, TRY));
    }

    @Test
    void rejectsBalanceInAnotherCurrencyThanTheOverdraftLimit() {
        BalancePolicy overdraft = BalancePolicy.overdraft(Money.of("200.00", TRY));
        Money balance = Money.of("900.00", USD);

        assertThatThrownBy(() -> overdraft.spendable(balance))
                .isInstanceOf(CurrencyMismatchException.class);
    }

    @ParameterizedTest
    @MethodSource("allPolicies")
    void rejectsNullBalance(BalancePolicy policy) {
        assertThatThrownBy(() -> policy.spendable(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("balance");
    }

    private static Stream<BalancePolicy> allPolicies() {
        return Stream.of(
                BalancePolicy.unlimited(),
                BalancePolicy.nonNegative(),
                BalancePolicy.overdraft(Money.of("200.00", TRY)));
    }
}
