package com.example.discharge.architecture;

import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.example.discharge.ledger.api.ApprovalGate;
import com.example.discharge.ledger.api.FactSnapshotReader;
import com.example.discharge.ledger.api.ReleaseHoldPolicy;
import com.example.discharge.ledger.api.SourcePageReader;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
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
    void verificationNeverTouchesModule1JpaEntities() {
        // its own tables (verification.repository) are entities too; every OTHER entity is off limits
        noClasses().that().resideInAPackage(VERIFICATION)
                .should().dependOnClassesThat(new DescribedPredicate<JavaClass>("are entities outside the verification package") {
                    @Override
                    public boolean test(JavaClass c) {
                        return c.isAnnotatedWith(jakarta.persistence.Entity.class)
                                && !c.getPackageName().startsWith("com.example.discharge.ledger.verification");
                    }
                })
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

    // ---- Phase 2B guard: only the two READ contracts are implemented; approval/release stay unimplemented

    private static final String LEDGER_SERVICE = "com.example.discharge.ledger.service..";

    @Test
    void approvalAndReleaseContractsStillHaveNoImplementationsOrUsers() {
        noClasses().should().implement(ApprovalGate.class).check(classes);
        noClasses().should().implement(ReleaseHoldPolicy.class).check(classes);
        noClasses().should().dependOnClassesThat().haveFullyQualifiedName(ApprovalGate.class.getName())
                .orShould().dependOnClassesThat().haveFullyQualifiedName(ReleaseHoldPolicy.class.getName())
                .check(classes);
    }

    @Test
    void theReadContractsAreImplementedOnlyInsideTheLedgerServicePackage() {
        noClasses().that().resideOutsideOfPackage(LEDGER_SERVICE).should().implement(FactSnapshotReader.class).check(classes);
        noClasses().that().resideOutsideOfPackage(LEDGER_SERVICE).should().implement(SourcePageReader.class).check(classes);
    }

    @Test
    void theReadAdaptersCannotWrite() {
        noClasses().that().implement(FactSnapshotReader.class).or().implement(SourcePageReader.class)
                .should().dependOnClassesThat().haveFullyQualifiedName("com.example.discharge.ledger.service.FactService")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("com.example.discharge.ledger.service.FactLedgerWriter")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("com.example.discharge.ledger.service.ConflictService")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("com.example.discharge.ledger.service.RevisionRecorder")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("com.example.discharge.ledger.repository.FactRevisionRepository")
                .check(classes);
        for (String write : new String[] {"save", "saveAll", "saveAndFlush", "delete", "deleteById", "deleteAll", "flush"}) {
            noClasses().that().implement(FactSnapshotReader.class).or().implement(SourcePageReader.class)
                    .should().callMethodWhere(target(name(write))).check(classes);
        }
    }

    @Test
    void verificationHasNoDependencyOnAnyLedgerRepository() {
        // it may save to ITS OWN repositories only
        noClasses().that().resideInAPackage(VERIFICATION)
                .should().dependOnClassesThat().resideInAPackage("com.example.discharge.ledger.repository..")
                .check(classes);
    }

    @Test
    void verificationRepositoriesAreUsedOnlyByTheVerificationServiceLayer() {
        noClasses().that().resideOutsideOfPackages("com.example.discharge.ledger.verification.service..",
                        "com.example.discharge.ledger.verification.repository..")
                .should().dependOnClassesThat().resideInAPackage("com.example.discharge.ledger.verification.repository..")
                .check(classes);
    }

    @Test
    void verificationHasNoWebLayerYetAndExposesNothingToPatients() {
        noClasses().that().resideInAPackage(VERIFICATION)
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "jakarta.servlet..",
                        "com.example.discharge.controller..", "com.example.discharge.service..")
                .check(classes);
    }
}