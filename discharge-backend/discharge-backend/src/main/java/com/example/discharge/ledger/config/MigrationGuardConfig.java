package com.example.discharge.ledger.config;

import java.sql.Connection;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Safety net around schema migrations:
 *  1. verifies the database connection (fails fast with a clear message, no credentials in it);
 *  2. refuses to migrate the legacy database "discharge_db";
 *  3. only then runs Flyway.
 */
@Configuration
public class MigrationGuardConfig {

    private static final Logger log = LoggerFactory.getLogger(MigrationGuardConfig.class);

    static final String PROTECTED_DATABASE = "discharge_db";

    @Bean
    public FlywayMigrationStrategy guardedMigrationStrategy(DataSource dataSource) {
        return (Flyway flyway) -> {
            String catalog = assertSafeToMigrate(dataSource);
            log.info("Database connection verified (schema '{}'); applying Flyway migrations", catalog);
            flyway.migrate();
        };
    }

    /** @return the connected schema name; throws if the connection fails or the schema is protected. */
    static String assertSafeToMigrate(DataSource dataSource) {
        String catalog;
        try (Connection c = dataSource.getConnection()) {
            if (!c.isValid(5)) {
                throw new IllegalStateException("Database connection is not valid; migrations not applied.");
            }
            catalog = c.getCatalog();
        } catch (java.sql.SQLException e) {
            // driver messages do not contain the password
            throw new IllegalStateException("Cannot connect to the database; migrations not applied: " + e.getMessage(), e);
        }
        if (catalog != null && PROTECTED_DATABASE.equalsIgnoreCase(catalog)) {
            throw new IllegalStateException("Refusing to run migrations on the protected legacy database '"
                    + PROTECTED_DATABASE + "'. Point DB_URL at the dedicated development database.");
        }
        return catalog;
    }
}