package dev.kaantopcu.kasa.postgres;

import java.sql.SQLException;

/**
 * Thrown when the PostgreSQL database behind a ledger cannot complete a request, for example because it
 * cannot be reached or a statement fails. The {@link SQLException} that caused it is its cause.
 *
 * <p>Business rules are still reported with their own exceptions; this one means the database failed.
 * If the connection is lost while a write is being committed, the write may or may not have been saved.
 * Retrying it with the same idempotency key is safe, because the ledger records a key at most once.
 */
public final class PostgresStoreException extends RuntimeException {

    PostgresStoreException(String message, SQLException cause) {
        super(message, cause);
    }
}
