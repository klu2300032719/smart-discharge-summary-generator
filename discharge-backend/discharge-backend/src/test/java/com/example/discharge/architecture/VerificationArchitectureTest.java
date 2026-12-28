package com.example.discharge.architecture;

import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.example.discharge.ledger.api.ApprovalGate;
import com.example.discharge.ledger.api.FactSnapshotReader;
import com.example.discharge.ledger.api.ReleaseHoldPolicy;
import com.example.discharge.ledger.api.SourcePageReader;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Structural guarantees for the verification engine: it can read Module 1 data only through ledger.api and
 * has no code path that could change a fact. Existing Module 1 rules live in LedgerArchitectureTest.
 */
class VerificationArchitectureTest {

    private static final String VERIFICATION = "com.example.discharge.ledger.verification..";
    private static final String RULES = "com.example.discharge.ledger.verification.rules..";
    private static final String DOMAIN = "com.example.discharge.ledger.verification.domain..";

    static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.example.discharge");
    }

    // ---- 1-5: the fact write paths are unreachable from verification

    private static void verificationMustNotDependOn(String fqcn) {
        noClasses().that().resideInAPackage(VERIFICATION)
                .should().dependOnClassesThat().haveFullyQualifiedName(fqcn).check(classes);
    }

    @Test
    void verificationCannotUseClinicalFactRepository() {
        verificationMustNotDependOn("com.example.discharge.ledger.repository.ClinicalFactRepository");
    }

    @Test
    void verificationCannotUseFactRevisionRepository() {
        verificationMustNotDependOn("com.example.discharge.ledger.repository.FactRevisionRepository");
    }

    @Test
    void verificationCannotUseFactService() {
        verificationMustNotDependOn("com.example.discharge.ledger.service.FactService");
    }

    @Test
    void verificationCannotUseFactLedgerWriter() {
        verificationMustNotDependOn("com.example.discharge.ledger.service.FactLedgerWriter");
    }

    @Test
    void verificationCannotUseConflictService() {
        verificationMustNotDependOn("com.example.discharge.ledger.service.ConflictService");
    }

    // ---- 6: Module 1 data is read through ledger.api only

    @Test
    void verificationReadsModule1OnlyThroughTheApiPackage() {
        noClasses().that().resideInAPackage(VERIFICATION)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.example.discharge.ledger.repository..", "com.example.discharge.ledger.service..",
                        "com.example.discharge.ledger.web..", "com.example.discharge.ledger.extraction..",
                        "com.example.discharge.ledger.ocr..", "com.example.discharge.ledger.config..",
                        "com.example.discharge.ledger.security..")
                .check(classes);
    }

    @Test
    void verificationNeverTouchesJpaEntities() {
        noClasses().that().resideInAPackage(VERIFICATION)
                .should().dependOnClassesThat().areAnnotatedWith(jakarta.persistence.Entity.class)
                .check(classes);
    }

    @Test
    void module1DoesNotDependOnVerificationExceptThroughApiContracts() {
        noClasses().that().resideInAPackage("com.example.discharge.ledger..")
                .and().resideOutsideOfPackage(VERIFICATION)
                .should().dependOnClassesThat().resideInAPackage(VERIFICATION)
                .check(classes);
        noClasses().that().resideInAPackage("com.example.discharge.ledger.api..")
                .should().dependOnClassesThat().resideInAPackage(VERIFICATION)
                .check(classes);
    }

    // ---- 7: rules (and the domain model) are pure

    @Test
    void rulesAreIndependentOfSpringPersistenceAndTheRestOfVerification() {
        noClasses().that().resideInAPackage(RULES)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "javax.sql..", "java.sql..",
                        "org.hibernate..", "com.example.discharge.ledger.repository..",
                        "com.example.discharge.ledger.verification.repository..",
                        "com.example.discharge.ledger.verification.service..",
                        "com.example.discharge.ledger.verification.web..")
                .check(classes);
    }

    @Test
    void rulesAreDeterministicNoClockRandomnessOrIdGeneration() {
        noClasses().that().resideInAPackage(RULES)
                .should().dependOnClassesThat().haveFullyQualifiedName("java.util.Random")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.util.concurrent.ThreadLocalRandom")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.security.SecureRandom")
                .orShould().callMethodWhere(target(name("now")))
                .orShould().callMethodWhere(target(name("randomUUID")))
                .orShould().callMethodWhere(target(name("currentTimeMillis")))
                .orShould().callMethodWhere(target(name("nanoTime")))
                .check(classes);
    }

    @Test
    void rulesHaveNoNetworkOrFileAccess() {
        noClasses().that().resideInAPackage(RULES)
                .should().dependOnClassesThat().resideInAnyPackage("java.net..", "java.io..", "java.nio.file..",
                        "org.springframework.web..")
                .check(classes);
    }

    @Test
    void domainModelIsPlainJava() {
        noClasses().that().resideInAPackage(DOMAIN)
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
                        "org.hibernate..", "com.example.discharge.ledger.verification.rules..",
                        "com.example.discharge.ledger.verification.service..",
                        "com.example.discharge.ledger.verification.web..")
                .check(classes);
    }

    // ---- Phase 2A guard: the ledger.api contracts must not be implemented or used yet

    @Test
    void phase2aContractsHaveNoImplementationsYet() {
        noClasses().should().implement(FactSnapshotReader.class).check(classes);
        noClasses().should().implement(SourcePageReader.class).check(classes);
        noClasses().should().implement(ApprovalGate.class).check(classes);
        noClasses().should().implement(ReleaseHoldPolicy.class).check(classes);
    }

    @Test
    void phase2aNoModule1ClassUsesTheApprovalOrReleaseContracts() {
        noClasses().that().resideInAPackage("com.example.discharge.ledger.service..")
                .or().resideInAPackage("com.example.discharge.ledger.web..")
                .should().dependOnClassesThat().haveFullyQualifiedName(ApprovalGate.class.getName())
                .orShould().dependOnClassesThat().haveFullyQualifiedName(ReleaseHoldPolicy.class.getName())
                .check(classes);
    }
}