package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.Objects;

record Sale(String key, Account wallet, Money amount) {

    Sale {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(wallet, "wallet");
        Objects.requireNonNull(amount, "amount");
    }

    Transaction transaction() {
        return Transaction.builder(key)
                .debit(Marketplace.bankFor(wallet), amount)
                .credit(wallet, amount)
                .build();
    }

    Transaction refund(String refundKey, Money refunded) {
        return Transaction.builder(refundKey)
                .refundOf(key)
                .debit(wallet, refunded)
                .credit(Marketplace.bankFor(wallet), refunded)
                .build();
    }
}
