package com.example.ryokai.db;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Replays the full Flyway chain against a fresh embedded PostgreSQL database —
 * the same thing that happens on first production boot against an empty Neon
 * database. Catches ordering bugs (e.g. a migration using a column that an
 * earlier migration never created) before they reach Render.
 */
class MigrationReplayTest {

    @Test
    void fullMigrationChainReplaysFromEmptyDatabase() throws Exception {
        try (EmbeddedPostgres pg = EmbeddedPostgres.builder().start()) {
            Flyway.configure()
                    .dataSource(pg.getPostgresDatabase())
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();

            try (Connection c = pg.getPostgresDatabase().getConnection();
                 Statement s = c.createStatement()) {
                ResultSet history = s.executeQuery(
                        "SELECT count(*) FROM flyway_schema_history WHERE success");
                assertTrue(history.next() && history.getInt(1) > 0,
                        "expected applied migrations to be recorded");

                ResultSet tables = s.executeQuery(
                        "SELECT count(*) FROM information_schema.tables " +
                        "WHERE table_schema = 'public' AND table_name IN ('users', 'roles', 'tasks', 'permissions')");
                assertTrue(tables.next() && tables.getInt(1) == 4,
                        "expected core tables to exist after replay");
            }
        }
    }
}
