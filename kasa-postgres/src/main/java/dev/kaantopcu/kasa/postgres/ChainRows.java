package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.AccountMarkedHeld;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.AccountStatusChanged;
import dev.kaantopcu.kasa.core.ledger.ChainRecord;
import dev.kaantopcu.kasa.core.ledger.PostedTransaction;

final class ChainRows {

    private static final String APPEND = """
            INSERT INTO kasa.chain_records (position, kind, recorded_at, previous_hash, hash)
            SELECT coalesce(max(position), 0) + 1, ?, ?, ?, ?
            FROM kasa.chain_records
            RETURNING position
            """;

    private ChainRows() {
    }

    static long append(Sql sql, ChainRecord chainRecord) {
        return sql.queryForOne(APPEND, row -> row.getLong("position"), kindOf(chainRecord),
                        chainRecord.recordedAt(), chainRecord.previousHash().value(), chainRecord.hash().value())
                .orElseThrow();
    }

    private static String kindOf(ChainRecord chainRecord) {
        return switch (chainRecord) {
            case PostedTransaction posted -> "transaction";
            case AccountOpened opened -> "account-opened";
            case AccountStatusChanged changed -> "account-status-changed";
            case AccountMarkedHeld marked -> "account-marked-held";
        };
    }
}
