package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class AccountRegistry {

    private final Map<AccountId, OpenedAccount> accountsById = new LinkedHashMap<>();
    private final Map<AccountId, List<AccountId>> idsByBranch = new HashMap<>();

    void open(Account account) {
        OpenedAccount opened = new OpenedAccount(account, AccountStatus.OPEN, false);
        if (accountsById.putIfAbsent(account.id(), opened) == null) {
            listUnderEveryBranch(account.id());
        }
    }

    private void listUnderEveryBranch(AccountId id) {
        Optional<AccountId> branch = Optional.of(id);
        while (branch.isPresent()) {
            idsByBranch.computeIfAbsent(branch.get(), key -> new ArrayList<>()).add(id);
            branch = branch.get().parent();
        }
    }

    void changeStatus(AccountId id, AccountStatus status) {
        accountsById.computeIfPresent(id, (key, opened) -> opened.withStatus(status));
    }

    void markHeld(AccountId id) {
        accountsById.computeIfPresent(id, (key, opened) -> opened.asHeld());
    }

    Optional<OpenedAccount> find(AccountId id) {
        return Optional.ofNullable(accountsById.get(id));
    }

    Collection<OpenedAccount> opened() {
        return Collections.unmodifiableCollection(accountsById.values());
    }

    List<AccountId> idsWithin(AccountId branch) {
        return Collections.unmodifiableList(idsByBranch.getOrDefault(branch, List.of()));
    }
}
