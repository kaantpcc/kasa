package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.BalancePolicy;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.ledger.AccountState;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.Transaction;
import dev.kaantopcu.kasa.core.money.Money;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

final class AccountRows {

    private static final String UNLIMITED = "unlimited";
    private static final String NON_NEGATIVE = "non-negative";
    private static final String OVERDRAFT = "overdraft";

    private static final String INSERT_ACCOUNT = """
            INSERT INTO kasa.accounts (position, id, currency, normal_balance, balance_policy, overdraft_limit)
            VALUES (?, ?, ?, ?, ?, ?)
            """;
    private static final String INSERT_STATUS_CHANGE = """
            INSERT INTO kasa.account_status_changes (position, account_id, status)
            VALUES (?, ?, ?)
            """;
    private static final String INSERT_MARKING_HELD = """
            INSERT INTO kasa.held_accounts (position, account_id)
            VALUES (?, ?)
            """;
    private static final String SELECT_STATE = """
            SELECT a.id, a.currency, a.normal_balance, a.balance_policy, a.overdraft_limit,
                   coalesce((SELECT s.status FROM kasa.account_status_changes s
                             WHERE s.account_id = a.id
                             ORDER BY s.position DESC LIMIT 1), 'OPEN') AS status,
                   EXISTS (SELECT 1 FROM kasa.held_accounts h WHERE h.account_id = a.id) AS held,
                   coalesce((SELECT e.balance_after FROM kasa.entries e
                             WHERE e.account_id = a.id
                             ORDER BY e.transaction_position DESC, e.line DESC LIMIT 1), 0) AS balance
            FROM kasa.accounts a
            """;
    private static final String FIND_DEFINITION = """
            SELECT id, currency, normal_balance, balance_policy, overdraft_limit
            FROM kasa.accounts
            WHERE id = ?
            """;
    private static final String FIND = SELECT_STATE + "WHERE a.id = ?";
    private static final String FIND_ALL = SELECT_STATE + "WHERE a.id = ANY (?)";
    private static final String FIND_WITHIN = SELECT_STATE + """
            WHERE a.id = ? OR starts_with(a.id, ?)
            ORDER BY a.position
            """;
    private static final String SEGMENT_SEPARATOR = ":";

    private AccountRows() {
    }

    static void insertAccount(Sql sql, long position, Account account) {
        BalancePolicy policy = account.balancePolicy();
        BigDecimal limit = policy instanceof BalancePolicy.Overdraft(Money overdraftLimit) ? overdraftLimit.amount() : null;
        sql.update(INSERT_ACCOUNT, position, account.id().value(), account.currency().getCurrencyCode(),
                account.normalBalance().name(), nameOf(policy), limit);
    }

    static void insertStatusChange(Sql sql, long position, AccountStatusChanged change) {
        sql.update(INSERT_STATUS_CHANGE, position, change.accountId().value(), change.status().name());
    }

    static void insertMarkingHeld(Sql sql, long position, AccountId accountId) {
        sql.update(INSERT_MARKING_HELD, position, accountId.value());
    }

    static Optional<AccountState> find(Sql sql, AccountId id) {
        return sql.queryForOne(FIND, AccountRows::stateOf, id.value());
    }

    static Map<AccountId, AccountState> findAll(Sql sql, Transaction transaction) {
        String[] ids = transaction.entries().stream()
                .map(entry -> entry.account().id().value())
                .distinct()
                .toArray(String[]::new);
        return sql.queryForList(FIND_ALL, AccountRows::stateOf, (Object) ids).stream()
                .collect(Collectors.toMap(state -> state.account().id(), Function.identity()));
    }

    static List<AccountState> findWithin(Sql sql, AccountId branch) {
        return sql.queryForList(FIND_WITHIN, AccountRows::stateOf, branch.value(), branch.value() + SEGMENT_SEPARATOR);
    }

    static Account definitionOf(Sql sql, String id) {
        return sql.queryForOne(FIND_DEFINITION, AccountRows::accountOf, id).orElseThrow();
    }

    static Account accountOf(ResultSet row) throws SQLException {
        Currency currency = Currency.getInstance(row.getString("currency"));
        return new Account(new AccountId(row.getString("id")), currency,
                Side.valueOf(row.getString("normal_balance")), policyOf(row, currency));
    }

    private static AccountState stateOf(ResultSet row) throws SQLException {
        Account account = accountOf(row);
        return new AccountState(account, AccountStatus.valueOf(row.getString("status")), row.getBoolean("held"),
                new Money(row.getBigDecimal("balance"), account.currency()));
    }

    private static BalancePolicy policyOf(ResultSet row, Currency currency) throws SQLException {
        BigDecimal limit = row.getBigDecimal("overdraft_limit");
        if (limit != null) {
            return BalancePolicy.overdraft(new Money(limit, currency));
        }
        return UNLIMITED.equals(row.getString("balance_policy")) ? BalancePolicy.unlimited() : BalancePolicy.nonNegative();
    }

    private static String nameOf(BalancePolicy policy) {
        return switch (policy) {
            case BalancePolicy.Unlimited unlimited -> UNLIMITED;
            case BalancePolicy.NonNegative nonNegative -> NON_NEGATIVE;
            case BalancePolicy.Overdraft overdraft -> OVERDRAFT;
        };
    }
}
