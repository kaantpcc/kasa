package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static dev.kaantopcu.kasa.postgres.SchemaFixture.CHECK_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.INSERT_CHAIN_RECORD;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.RECORDED_AT;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.UNIQUE_VIOLATION;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.assertRejected;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.count;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.execute;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.hashAt;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.inRolledBackTransaction;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.insertChainRecord;
import static org.assertj.core.api.Assertions.assertThat;

class SchemaTest {

    private static final String OPENED = "account-opened";

    @Test
    void createsTablesInKasaSchema() throws SQLException {
        inRolledBackTransaction(connection -> assertThat(tablesInKasaSchema(connection)).containsExactlyInAnyOrder(
                "flyway_schema_history", "chain_records", "accounts", "account_status_changes", "held_accounts",
                "transactions", "entries", "holds", "hold_settlements"));
    }

    @Test
    void keepsAccountIdsAndKeysInByteOrder() throws SQLException {
        inRolledBackTransaction(connection -> assertThat(count(connection, """
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = 'kasa' AND table_name <> 'flyway_schema_history'
                  AND collation_name IS DISTINCT FROM 'C'
                  AND (column_name = 'id' OR column_name LIKE '%account_id' OR column_name LIKE '%_key'
                       OR column_name IN ('refund_of', 'settled_by'))
                """)).isZero());
    }

    @Test
    void rejectsUnknownKindOfChainRecord() {
        assertRejected(CHECK_VIOLATION, connection -> insertChainRecord(connection, 1, "payment"));
    }

    @Test
    void rejectsHashThatIsNotLowercaseHex() {
        assertRejected(CHECK_VIOLATION, connection ->
                execute(connection, INSERT_CHAIN_RECORD, 1, OPENED, RECORDED_AT, hashAt(0), "A".repeat(64)));
    }

    @Test
    void rejectsSecondRecordLinkedToSamePreviousRecord() {
        assertRejected(UNIQUE_VIOLATION, connection -> {
            execute(connection, INSERT_CHAIN_RECORD, 1, OPENED, RECORDED_AT, hashAt(0), hashAt(1));
            execute(connection, INSERT_CHAIN_RECORD, 2, OPENED, RECORDED_AT, hashAt(0), hashAt(2));
        });
    }

    private static List<String> tablesInKasaSchema(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'kasa'");
             ResultSet result = statement.executeQuery()) {
            List<String> tables = new ArrayList<>();
            while (result.next()) {
                tables.add(result.getString("table_name"));
            }
            return tables;
        }
    }
}
