package com.example.discharge.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Keeps unverified facts away from everything that could show them to a patient. */
class LedgerArchitectureTest {

    static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.example.discharge");
    }

    @Test
    void onlyLedgerServicesMayUseTheFactRepositories() {
        classes().that().haveSimpleName("ClinicalFactRepository").or().haveSimpleName("FactRevisionRepository")
                .should().onlyBeAccessed().byClassesThat().resideInAnyPackage(
                        "com.example.discharge.ledger.service..", "com.example.discharge.ledger.repository..")
                .check(classes);
    }

    @Test
    void codeOutsideTheLedgerMayOnlyUseTheApprovedFactsApi() {
        noClasses().that().resideOutsideOfPackage("com.example.discharge.ledger..")
                .and().resideInAPackage("com.example.discharge..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.example.discharge.ledger.domain..", "com.example.discharge.ledger.repository..",
                        "com.example.discharge.ledger.service..", "com.example.discharge.ledger.web..",
                        "com.example.discharge.ledger.extraction..", "com.example.discharge.ledger.ocr..",
                        "com.example.discharge.ledger.security..", "com.example.discharge.ledger.config..")
                .check(classes);
    }

    @Test
    void theApiPackageExposesNoEntitiesOrRepositories() {
        noClasses().that().resideInAPackage("com.example.discharge.ledger.api..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.example.discharge.ledger.repository..", "com.example.discharge.ledger.service..")
                .check(classes);
    }

    @Test
    void webControllersGoThroughServicesNeverRepositories() {
        noClasses().that().resideInAPackage("com.example.discharge.ledger.web..")
                .should().dependOnClassesThat().resideInAPackage("com.example.discharge.ledger.repository..")
                .check(classes);
    }

    @Test
    void theLedgerDoesNotDependOnLegacyControllersOrGenerationServices() {
        noClasses().that().resideInAPackage("com.example.discharge.ledger..")
                .should().dependOnClassesThat().resideInAnyPackage("com.example.discharge.controller..")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("com.example.discharge.service.DischargeService")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("com.example.discharge.service.AIService")
                .check(classes);
    }

    @Test
    void entitiesAreNotUsedByTheApprovedFactsProviderContract() {
        noClasses().that().resideInAPackage("com.example.discharge.ledger.api..")
                .should().dependOnClassesThat().areAnnotatedWith(jakarta.persistence.Entity.class)
                .check(classes);
    }
}