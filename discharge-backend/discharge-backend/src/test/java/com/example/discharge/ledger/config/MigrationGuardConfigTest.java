package com.example.discharge.ledger.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class MigrationGuardConfigTest {

    private DriverManagerDataSource h2(String name) {
        return new DriverManagerDataSource("jdbc:h2:mem:" + name + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
    }

    @Test
    void refusesTheLegacyDatabase() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> MigrationGuardConfig.assertSafeToMigrate(h2("discharge_db")));
        assertTrue(e.getMessage().contains("protected legacy database"));
    }

    @Test
    void allowsTheDevelopmentDatabase() {
        assertEquals("discharge_research_dev",
                MigrationGuardConfig.assertSafeToMigrate(h2("discharge_research_dev")).toLowerCase());
    }

    @Test
    void failsFastWhenConnectionImpossible() {
        DriverManagerDataSource bad = new DriverManagerDataSource("jdbc:h2:tcp://localhost:1/none", "sa", "");
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> MigrationGuardConfig.assertSafeToMigrate(bad));
        assertTrue(e.getMessage().startsWith("Cannot connect"));
    }
}
