package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.Hash;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static dev.kaantopcu.kasa.postgres.SchemaFixture.execute;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.hashAt;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.postTransaction;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostgresWriteStoreAccountsTest {

    private static final Currency TRY = Currency.getInstance("TRY");
    private static final Instant RECORDED_AT = Instant.parse("2026-12-18T10:15:30.123456Z");
    private static final Account WALLET = Account.creditNormal("seller:42:wallet", TRY, BalancePolicy.nonNegative());
    private static final String INSERT_ENTRY = "INSERT INTO kasa.entries "
            + "(transaction_position, line, account_id, side, amount, balance_after) VALUES (?, ?, ?, ?, ?, ?)";

    private Connection connection;
    private PostgresWriteStore store;

    @BeforeEach
    void startTransaction() throws SQLException {
        connection = TestDatabase.migrated().getConnection();
        connection.setAutoCommit(false);
        store = new PostgresWriteStore(connection);
    }

    @AfterEach
    void rollBack() throws SQLException {
        connection.rollback();
        connection.close();
    }

    @Test
    void findsNothingForAccountThatWasNotOpened() {
        assertThat(store.findAccount(WALLET.id())).isEmpty();
    }

    @Test
    void findsOpenedAccountOpenAndEmpty() {
        store.open(opening(WALLET, 1));

        assertThat(store.findAccount(WALLET.id()))
                .contains(new AccountState(WALLET, AccountStatus.OPEN, false, Money.zero(TRY)));
    }

    @ParameterizedTest
    @MethodSource("balancePolicies")
    void keepsBalancePolicyOfOpenedAccount(BalancePolicy policy) {
        Account account = Account.debitNormal("fees", TRY, policy);

        store.open(opening(account, 1));

        assertThat(store.findAccount(account.id())).map(AccountState::account).contains(account);
    }

    @Test
    void findsLatestStatus() {
        store.open(opening(WALLET, 1));
        store.changeStatus(statusChange(AccountStatus.FROZEN, 2));
        store.changeStatus(statusChange(AccountStatus.CLOSED, 3));

        assertThat(store.findAccount(WALLET.id())).map(AccountState::status).contains(AccountStatus.CLOSED);
    }

    @Test
    void findsAccountMarkedHeld() {
        store.open(opening(WALLET, 1));
        store.markHeld(new AccountMarkedHeld(WALLET.id(), RECORDED_AT, hash(1), hash(2)));

        assertThat(store.findAccount(WALLET.id())).map(AccountState::held).contains(true);
    }

    @Test
    void findsBalanceAfterLatestLine() throws SQLException {
        store.open(opening(WALLET, 1));
        postTransaction(connection, 2, "order-1");
        execute(connection, INSERT_ENTRY, 2, 1, WALLET.id().value(), "CREDIT", amount("100.00"), amount("100.00"));
        postTransaction(connection, 3, "order-2");
        execute(connection, INSERT_ENTRY, 3, 1, WALLET.id().value(), "CREDIT", amount("150.50"), amount("250.50"));

        assertThat(store.findAccount(WALLET.id())).map(AccountState::balance).contains(Money.of("250.50", TRY));
    }

    @Test
    void findsOnlyOpenedAccountsOfTransaction() {
        Account cash = Account.debitNormal("cash", TRY, BalancePolicy.unlimited());
        store.open(opening(WALLET, 1));

        Map<AccountId, AccountState> found = store.accountsOf(Transaction.builder("order-1")
                .debit(cash, Money.of("100.00", TRY))
                .credit(WALLET, Money.of("100.00", TRY))
                .build());

        assertThat(found).containsOnly(
                Map.entry(WALLET.id(), new AccountState(WALLET, AccountStatus.OPEN, false, Money.zero(TRY))));
    }

    @Test
    void findsStateOfEveryAccountOfTransactionOnce() {
        Account cash = Account.debitNormal("cash", TRY, BalancePolicy.unlimited());
        store.open(opening(WALLET, 1));
        store.open(opening(cash, 2));
        store.changeStatus(statusChange(AccountStatus.FROZEN, 3));

        Map<AccountId, AccountState> found = store.accountsOf(Transaction.builder("order-1")
                .debit(cash, Money.of("60.00", TRY))
                .debit(cash, Money.of("40.00", TRY))
                .credit(WALLET, Money.of("100.00", TRY))
                .build());

        assertThat(found).containsOnly(
                Map.entry(cash.id(), new AccountState(cash, AccountStatus.OPEN, false, Money.zero(TRY))),
                Map.entry(WALLET.id(), new AccountState(WALLET, AccountStatus.FROZEN, false, Money.zero(TRY))));
    }

    @Test
    void addsEveryAccountChangeToChainInOrder() throws SQLException {
        store.open(opening(WALLET, 1));
        store.changeStatus(statusChange(AccountStatus.FROZEN, 2));
        store.markHeld(new AccountMarkedHeld(WALLET.id(), RECORDED_AT, hash(2), hash(3)));

        assertThat(chainRows()).containsExactly(
                "1 account-opened " + hashAt(1),
                "2 account-status-changed " + hashAt(2),
                "3 account-marked-held " + hashAt(3));
    }

    @Test
    void keepsRecordingTimeToMicrosecond() throws SQLException {
        store.open(opening(WALLET, 1));

        try (PreparedStatement statement = connection.prepareStatement("SELECT recorded_at FROM kasa.chain_records");
             ResultSet row = statement.executeQuery()) {
            row.next();
            assertThat(row.getObject("recorded_at", OffsetDateTime.class).toInstant()).isEqualTo(RECORDED_AT);
        }
    }

    @Test
    void reportsRejectedStatementAsStoreFailure() {
        store.open(opening(WALLET, 1));

        assertThatThrownBy(() -> store.open(opening(WALLET, 2)))
                .isInstanceOf(PostgresStoreException.class)
                .cause()
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("23505"));
    }

    private static Stream<BalancePolicy> balancePolicies() {
        return Stream.of(BalancePolicy.unlimited(), BalancePolicy.nonNegative(),
                BalancePolicy.overdraft(Money.of("500.00", TRY)));
    }

    private static AccountOpened opening(Account account, long position) {
        return new AccountOpened(account, RECORDED_AT, hash(position - 1), hash(position));
    }

    private static AccountStatusChanged statusChange(AccountStatus status, long position) {
        return new AccountStatusChanged(WALLET.id(), status, RECORDED_AT, hash(position - 1), hash(position));
    }

    private static Hash hash(long position) {
        return new Hash(hashAt(position));
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }

    private List<String> chainRows() throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT position, kind, hash FROM kasa.chain_records ORDER BY position");
             ResultSet rows = statement.executeQuery()) {
            List<String> chain = new ArrayList<>();
            while (rows.next()) {
                chain.add(rows.getLong("position") + " " + rows.getString("kind") + " " + rows.getString("hash"));
            }
            return chain;
        }
    }
}
