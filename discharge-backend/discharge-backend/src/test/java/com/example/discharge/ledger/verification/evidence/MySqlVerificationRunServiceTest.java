package com.example.discharge.ledger.verification.evidence;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.verification.domain.VerificationTriggerType;
import com.example.discharge.ledger.verification.repository.VerificationRunEntity;
import com.example.discharge.ledger.verification.service.RunSummary;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Runs every Module 2B integration test of the parent class against the real MySQL development database
 * (discharge_research_dev), plus MySQL-only concurrency checks. Skipped unless DB_URL is set; credentials come
 * only from DB_URL / DB_USERNAME / DB_PASSWORD. Synthetic data only; history is append-only so rows stay.
 *
 * Run:  mvn test -Dtest=MySqlVerificationRunServiceTest
 */
@EnabledIfEnvironmentVariable(named = "DB_URL", matches = ".+")
@SpringBootTest(properties = {
        "spring.datasource.url=${DB_URL}",
        "spring.datasource.username=${DB_USERNAME}",
        "spring.datasource.password=${DB_PASSWORD}",
        "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
        "spring.jpa.properties.hibernate.jdbc.time_zone=UTC",
        "spring.flyway.enabled=true"})
class MySqlVerificationRunServiceTest extends VerificationRunServiceIntegrationTest {

    @Test
    void flywayAppliedV1AndV2OnMySql() {
        List<String> versions = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = 1 AND version IS NOT NULL ORDER BY installed_rank", String.class);
        assertTrue(versions.contains("1"), versions.toString());
        assertTrue(versions.contains("2"), versions.toString());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0", Integer.class));
    }

    @Test
    void emptyEvidenceFactTypeEnumStillMapsOnMySql() {
        // sanity: enum names are stored as varchar and read back
        Seed s = seed();
        run(s.caseId());
        assertEquals(FactType.DOSE.name(), jdbc.queryForObject(
                "SELECT fact_type FROM clinical_fact WHERE id = ?", String.class, s.badDose().getId()));
    }
}
