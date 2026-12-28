package com.example.discharge.ledger.verification.eval;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.verification.domain.EvidenceState;
import com.example.discharge.ledger.verification.domain.FindingSeverity;
import com.example.discharge.ledger.verification.domain.FindingType;
import com.example.discharge.ledger.verification.domain.SupportState;
import com.example.discharge.ledger.verification.eval.EvalCase.*;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Reproducibility, format and consistency checks of the synthetic evaluation fixtures.
 * No detection rule is exercised here: that comes with Modules 2B to 2D.
 */
class SyntheticCaseGeneratorTest {

    static final long SEED = 20260101L;
    static final Path TOOL_DIR = Path.of(System.getProperty("basedir", "."), "..", "..", "tools", "verification-eval").normalize();
    static final Path CASE_DIR = TOOL_DIR.resolve("cases").resolve("seed-" + SEED);
    static final Set<String> RULE_IDS = Set.of("E01", "E02", "E03", "E04", "E05", "E06", "E07", "M01", "M02", "M03",
            "M04", "M05", "M06", "M07", "M08", "M09", "S01", "S02", "S03", "S04", "S05");

    static List<EvalCase> cases() {
        return new SyntheticCaseGenerator(SEED).generate();
    }

    // ------------------------------------------------------------------ regeneration (opt-in)

    @Test
    void regenerateCommittedFixturesWhenRequested() throws IOException {
        if (!Boolean.getBoolean("verification.eval.write")) return;
        EvalCaseIO.write(CASE_DIR, EvalCaseIO.render(SEED, cases()));
    }

    // ------------------------------------------------------------------ determinism

    @Test
    void sameSeedProducesIdenticalCases() {
        List<EvalCase> a = new SyntheticCaseGenerator(SEED).generate();
        List<EvalCase> b = new SyntheticCaseGenerator(SEED).generate();
        assertEquals(a, b);
        assertEquals(EvalCaseIO.render(SEED, a), EvalCaseIO.render(SEED, b));
    }

    @Test
    void differentSeedsProduceDifferentContent() {
        assertNotEquals(EvalCaseIO.render(1, new SyntheticCaseGenerator(1).generate()).get("substring-trap-dose.json").replace("SYNTH-1-", ""),
                EvalCaseIO.render(2, new SyntheticCaseGenerator(2).generate()).get("substring-trap-dose.json").replace("SYNTH-2-", ""));
        // across several seeds the generator really varies its choices
        long distinct = java.util.stream.LongStream.rangeClosed(1, 20)
                .mapToObj(s -> new SyntheticCaseGenerator(s).generate().get(0).documents().get(0).pages().get(0).text())
                .distinct().count();
        assertTrue(distinct > 3, "expected varied output across seeds, got " + distinct);
    }

    @Test
    void committedFixturesEqualWhatTheGeneratorProduces() throws IOException {
        Map<String, String> expected = EvalCaseIO.render(SEED, cases());
        for (Map.Entry<String, String> e : expected.entrySet()) {
            Path file = CASE_DIR.resolve(e.getKey());
            assertTrue(Files.exists(file), "missing fixture " + file + " (run with -Dverification.eval.write=true)");
            assertEquals(e.getValue(), EvalCaseIO.read(file), "fixture out of date: " + e.getKey());
        }
        try (var listing = Files.list(CASE_DIR)) {
            assertEquals(expected.size(), listing.count(), "unexpected extra files in " + CASE_DIR);
        }
    }

    @Test
    void indexHashesMatchTheCaseFiles() throws IOException {
        JsonNode index = EvalCaseIO.MAPPER.readTree(EvalCaseIO.read(CASE_DIR.resolve("index.json")));
        assertEquals(SEED, index.get("seed").asLong());
        for (JsonNode entry : index.get("cases")) {
            String text = EvalCaseIO.read(CASE_DIR.resolve(entry.get("file").asString()));
            assertEquals(EvalCaseIO.sha256(text), entry.get("sha256").asString());
        }
    }

    // ------------------------------------------------------------------ format

    @Test
    void everyCommittedCaseValidatesAgainstTheSchema() throws IOException {
        Schema schema;
        try (var in = Files.newInputStream(TOOL_DIR.resolve("schema").resolve("verification-case.schema.json"))) {
            schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(in, InputFormat.JSON);
        }
        for (EvalCase c : cases()) {
            JsonNode node = EvalCaseIO.MAPPER.readTree(EvalCaseIO.read(CASE_DIR.resolve(EvalCaseIO.fileName(c))));
            List<Error> errors = schema.validate(node);
            assertTrue(errors.isEmpty(), c.caseId() + ": " + errors);
        }
    }

    @Test
    void schemaRejectsNonSyntheticOrBannerlessCases() throws IOException {
        Schema schema;
        try (var in = Files.newInputStream(TOOL_DIR.resolve("schema").resolve("verification-case.schema.json"))) {
            schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(in, InputFormat.JSON);
        }
        String good = EvalCaseIO.read(CASE_DIR.resolve("clean-medication.json"));
        assertTrue(schema.validate(EvalCaseIO.MAPPER.readTree(good)).isEmpty());
        assertFalse(schema.validate(EvalCaseIO.MAPPER.readTree(good.replace("\"synthetic\" : true", "\"synthetic\" : false"))).isEmpty());
        assertFalse(schema.validate(EvalCaseIO.MAPPER.readTree(good.replace("SYNTHETIC TEST DOCUMENT", "ORDINARY DOCUMENT"))).isEmpty());
    }

    // ------------------------------------------------------------------ synthetic-only safeguards

    private static final Pattern LOOKS_PERSONAL = Pattern.compile(
            "[\\w.+-]+@[\\w-]+\\.[\\w.]+|\\b\\d{8,}\\b|\\b\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}\\b|(?i)\\b(mr|mrs|ms|dr)\\.? [a-z]+");

    @Test
    void everyCaseIsMarkedSyntheticAndContainsNothingThatLooksPersonal() {
        for (EvalCase c : cases()) {
            assertTrue(c.synthetic());
            assertTrue(c.caseId().startsWith("SYNTH-"));
            for (EvalDocument d : c.documents()) {
                for (EvalPage p : d.pages()) {
                    assertTrue(p.text().contains(SyntheticCaseGenerator.BANNER), c.caseId());
                    assertFalse(LOOKS_PERSONAL.matcher(p.text()).find(), "personal-looking text in " + c.caseId());
                }
            }
        }
    }

    @Test
    void documentsCarryNoDatesOrOrderingSoChronologyCannotBeInferred() throws IOException {
        for (EvalCase c : cases()) {
            String json = EvalCaseIO.toJson(c).toLowerCase();
            assertFalse(json.contains("\"date\""), c.caseId());
            assertFalse(json.contains("uploadedat") || json.contains("registeredat") || json.contains("timestamp"), c.caseId());
        }
    }

    // ------------------------------------------------------------------ internal consistency

    @Test
    void evidenceOffsetsPointAtTheEvidenceText() {
        for (EvalCase c : cases()) {
            for (EvalFact f : c.facts()) {
                String page = c.documents().stream().filter(d -> d.documentId().equals(f.documentId())).findFirst().orElseThrow()
                        .pages().stream().filter(p -> p.pageNo() == f.pageNo()).findFirst().orElseThrow().text();
                assertEquals(f.evidenceText(), page.substring(f.evidenceStart(), f.evidenceEnd()), c.caseId() + "/" + f.key());
                assertEquals(f.extractedValue(), f.currentValue(), "fixtures contain no corrections");
                assertEquals("UNVERIFIED", f.status());
            }
        }
    }

    @Test
    void manifestsReferenceRealFactsAndValidVocabulary() {
        for (EvalCase c : cases()) {
            Set<String> keys = c.facts().stream().map(EvalFact::key).collect(java.util.stream.Collectors.toSet());
            for (EvalFact f : c.facts()) FactType.valueOf(f.factType());
            for (ExpectedFinding e : c.expected().findings()) {
                assertTrue(RULE_IDS.contains(e.ruleId()), e.ruleId());
                FindingType.valueOf(e.findingType());
                FindingSeverity sev = FindingSeverity.valueOf(e.severity());
                assertEquals(sev.requiresReview(), e.reviewRequired(), c.caseId() + " review flag must follow severity");
                assertTrue(keys.contains(e.primaryFactKey()));
                assertTrue(e.comparisonFactKey() == null || keys.contains(e.comparisonFactKey()));
            }
            for (ForbiddenFinding m : c.expected().mustNotReport()) {
                FindingType.valueOf(m.findingType());
                assertTrue(keys.containsAll(m.factKeys()));
                assertFalse(m.reason().isBlank());
            }
            for (ExpectedFactState s : c.expected().factStates()) {
                assertTrue(keys.contains(s.factKey()));
                EvidenceState.valueOf(s.evidenceState());
                SupportState.valueOf(s.supportState());
            }
            assertTrue(c.expected().severityProvisional());
            // nothing that must not be reported may also be expected
            for (ForbiddenFinding m : c.expected().mustNotReport()) {
                assertTrue(c.expected().findings().stream().noneMatch(e -> e.findingType().equals(m.findingType())
                        && (m.factKeys().contains(e.primaryFactKey()))), c.caseId());
            }
        }
    }

    @Test
    void cleanAndControlCasesExpectNoDetectionsAndNonEnglishIsNeverAssessed() {
        for (EvalCase c : cases()) {
            if (c.category().equals("CLEAN")) assertTrue(c.expected().findings().isEmpty(), c.caseId());
            boolean english = c.documents().stream().allMatch(d -> d.language().equals("eng"));
            if (!english) {
                assertTrue(c.expected().findings().isEmpty(), c.caseId());
                assertTrue(c.expected().factStates().stream().allMatch(s -> s.supportState().equals("NOT_ASSESSED")), c.caseId());
            }
        }
    }

    @Test
    void theRequiredInitialScenariosArePresent() {
        Set<String> scenarios = cases().stream().map(EvalCase::scenario).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("clean-medication", "substring-trap-dose", "equivalent-units", "negation-dropped",
                "negation-conflict", "conflicting-doses", "non-english-not-assessed"), scenarios);
    }

    // ------------------------------------------------------------------ Module 1 baseline claims are true

    private static String compact(String s) {
        return s.replaceAll("\\s+", "").toLowerCase();
    }

    @Test
    void module1WeaknessesDocumentedInTheBaselineAreReal() {
        EvalCase trap = byScenario("substring-trap-dose");
        assertEquals("GROUNDED", trap.expected().module1Baseline().groundingStatus().get("dose"),
                "F1: Module 1 accepts 500 mg as supported by 'Tab ... 1500 mg'");

        EvalCase negation = byScenario("negation-dropped");
        assertEquals("GROUNDED", negation.expected().module1Baseline().groundingStatus().get("allergy"),
                "F2: Module 1 accepts 'penicillin allergy' as supported by 'No penicillin allergy'");

        for (String scenario : List.of("equivalent-units", "conflicting-doses")) {
            EvalCase c = byScenario(scenario);
            assertTrue(c.expected().module1Baseline().conflictFlagged());
            String v1 = c.facts().stream().filter(f -> f.key().equals("dose1")).findFirst().orElseThrow().currentValue();
            String v2 = c.facts().stream().filter(f -> f.key().equals("dose2")).findFirst().orElseThrow().currentValue();
            assertNotEquals(compact(v1), compact(v2), "ConflictService compares compact strings, so it would flag " + scenario);
        }
    }

    private static EvalCase byScenario(String scenario) {
        return cases().stream().filter(c -> c.scenario().equals(scenario)).findFirst().orElseThrow();
    }
}