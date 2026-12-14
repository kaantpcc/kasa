package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// Not thread-safe on its own: InMemoryLedger calls it only while holding its read or write lock.
// Each account is also listed under its own id and every parent id, so that a branch is found
// without scanning every account (ADR-0019).
final class AccountRegistry {

    private final Map<AccountId, Account> accountsById = new LinkedHashMap<>();
    private final Map<AccountId, AccountStatus> statusesById = new HashMap<>();
    private final Set<AccountId> heldAccountIds = new HashSet<>();
    private final Map<AccountId, List<Account>> accountsByBranch = new HashMap<>();

    void open(Account account) {
        if (accountsById.putIfAbsent(account.id(), account) == null) {
            statusesById.put(account.id(), AccountStatus.OPEN);
            listUnderEveryBranch(account);
        }
    }

    private void listUnderEveryBranch(Account account) {
        Optional<AccountId> branch = Optional.of(account.id());
        while (branch.isPresent()) {
            accountsByBranch.computeIfAbsent(branch.get(), id -> new ArrayList<>()).add(account);
            branch = branch.get().parent();
        }
    }

    void changeStatus(AccountId id, AccountStatus status) {
        statusesById.put(id, status);
    }

    void markHeld(AccountId id) {
        heldAccountIds.add(id);
    }

    Optional<Account> find(AccountId id) {
        return Optional.ofNullable(accountsById.get(id));
    }

    AccountStatus statusOf(AccountId id) {
        return statusesById.get(id);
    }

    boolean isHeld(AccountId id) {
        return heldAccountIds.contains(id);
    }

    List<Account> opened() {
        return List.copyOf(accountsById.values());
    }

    List<Account> accountsWithin(AccountId branch) {
        List<Account> branchAccounts = accountsByBranch.get(branch);
        if (branchAccounts == null) {
            throw new AccountNotOpenException(branch);
        }
        return List.copyOf(branchAccounts);
    }
}
