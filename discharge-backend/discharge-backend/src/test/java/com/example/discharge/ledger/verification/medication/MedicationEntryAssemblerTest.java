package com.example.discharge.ledger.verification.medication;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.api.ContentHashes;
import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.domain.FactOrigin;
import com.example.discharge.ledger.domain.FactStatus;
import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.domain.GroundingStatus;
import com.example.discharge.ledger.verification.rules.medication.MedicationEntry;
import com.example.discharge.ledger.verification.rules.medication.MedicationEntryAssembler;
import com.example.discharge.ledger.verification.rules.medication.MedicationEntryAssembler.Result;
import com.example.discharge.ledger.verification.rules.medication.MedicationRouteNormalizer.Route;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Synthetic facts only. */
class MedicationEntryAssemblerTest {

    private static final String CASE = "case-1";

    private static FactSnapshot fact(String id, FactType type, String group, String value) {
        return fact(id, type, group, value, value, "doc-1", FactStatus.UNVERIFIED);
    }

    private static FactSnapshot fact(String id, FactType type, String group, String extracted, String current,
                                     String doc, FactStatus status) {
        String quote = "evidence " + id;
        EvidenceSnapshot ev = new EvidenceSnapshot(doc, 1, quote, 0, quote.length(), ContentHashes.sha256Hex("page " + doc));
        return new FactSnapshot(id, CASE, type, group, FactOrigin.EXTRACTED, extracted, current, status, ev,
                GroundingStatus.GROUNDED, null, null, null, 3);
    }

    private static List<FactSnapshot> fullEntry(String g, String prefix) {
        return List.of(fact(prefix + "n", FactType.MEDICATION_NAME, g, "Metformin"),
                fact(prefix + "d", FactType.DOSE, g, "500 mg"),
                fact(prefix + "f", FactType.FREQUENCY, g, "twice daily"),
                fact(prefix + "u", FactType.DURATION, g, "2 weeks"),
                fact(prefix + "r", FactType.ROUTE, g, "PO"));
    }

    @Test
    void groupsFactsByGroupIdAndInterpretsTheRecordedValues() {
        List<FactSnapshot> facts = new ArrayList<>(fullEntry("g1", "a"));
        facts.addAll(fullEntry("g2", "b"));
        Result r = MedicationEntryAssembler.assemble(facts);

        assertEquals(2, r.entries().size());
        assertTrue(r.unassigned().isEmpty());
        MedicationEntry e = r.entries().get(0);
        assertEquals("g1", e.groupId());
        assertEquals(List.of(), e.issues());
        assertEquals(5, e.allFacts().size());
        assertEquals("metformin", e.normalizedName().value());
        assertEquals("500 mg", e.dose().value().canonical());
        assertEquals("2/24h", e.frequency().value().canonical());
        assertEquals("2 week", e.duration().value().canonical());
        assertEquals(Route.ORAL, e.route().value());
        assertEquals(List.of("doc-1"), e.documentIds());
    }

    @Test
    void nonMedicationFactsAreIgnored() {
        List<FactSnapshot> facts = new ArrayList<>(fullEntry("g1", "a"));
        facts.add(fact("x1", FactType.DIAGNOSIS, null, "Synthetic condition"));
        facts.add(fact("x2", FactType.ALLERGY, null, "Synthetic allergy"));
        facts.add(fact("x3", FactType.INSTRUCTION, "g1", "Rest")); // not a medication field even with a group id
        Result r = MedicationEntryAssembler.assemble(facts);
        assertEquals(1, r.entries().size());
        assertEquals(5, r.entries().get(0).allFacts().size());
        assertTrue(r.unassigned().isEmpty());
    }

    @Test
    void missingAttributesAreReportedNeverFilledIn() {
        List<FactSnapshot> facts = List.of(fact("n", FactType.MEDICATION_NAME, "g", "Metformin"),
                fact("d", FactType.DOSE, "g", "500 mg"));
        MedicationEntry e = MedicationEntryAssembler.assemble(facts).entries().get(0);
        assertEquals(List.of("duration_missing", "frequency_missing", "route_missing"), e.issues());
        assertTrue(e.isMissing(FactType.ROUTE));
        assertEquals("route_missing", e.route().reason());
        assertEquals("frequency_missing", e.frequency().reason());
        assertEquals("duration_missing", e.duration().reason());
        assertTrue(e.dose().isOk());
    }

    @Test
    void aGroupWithoutANameIsStillAnEntryWithAnExplicitIssue() {
        MedicationEntry e = MedicationEntryAssembler.assemble(List.of(fact("d", FactType.DOSE, "g", "500 mg")))
                .entries().get(0);
        assertEquals("name_missing", e.normalizedName().reason());
        assertTrue(e.issues().contains("name_missing"));
    }

    @Test
    void duplicateAttributesAreNeverResolved() {
        List<FactSnapshot> facts = new ArrayList<>(fullEntry("g", "a"));
        facts.add(fact("d2", FactType.DOSE, "g", "250 mg"));
        facts.add(fact("n2", FactType.MEDICATION_NAME, "g", "Metformin"));
        MedicationEntry e = MedicationEntryAssembler.assemble(facts).entries().get(0);
        assertEquals(List.of("dose_duplicate", "name_duplicate"), e.issues());
        assertTrue(e.isDuplicated(FactType.DOSE));
        assertEquals(2, e.count(FactType.DOSE));
        assertTrue(e.single(FactType.DOSE).isEmpty());
        assertEquals("dose_duplicate", e.dose().reason());
        assertEquals("name_duplicate", e.normalizedName().reason()); // even if the two names are equal
        assertEquals(List.of("a" + "d", "d2"), e.factsOf(FactType.DOSE).stream().map(FactSnapshot::factId).toList());
        assertTrue(e.frequency().isOk()); // the other attributes are unaffected
    }

    @Test
    void facts_withoutAGroupIdAreUnassignedAndNeverGuessedIntoAnEntry() {
        List<FactSnapshot> facts = new ArrayList<>(fullEntry("g", "a"));
        facts.add(fact("z-dose", FactType.DOSE, null, "500 mg"));
        facts.add(fact("y-name", FactType.MEDICATION_NAME, "  ", "Metformin")); // blank group id
        Result r = MedicationEntryAssembler.assemble(facts);
        assertEquals(1, r.entries().size());
        assertEquals(List.of("y-name", "z-dose"), r.unassigned().stream().map(u -> u.fact().factId()).toList());
        r.unassigned().forEach(u -> assertEquals(MedicationEntryAssembler.GROUP_ID_MISSING, u.reason()));
        assertEquals(5, r.entries().get(0).allFacts().size()); // identical dose text was NOT attached
    }

    @Test
    void entriesFromDifferentDocumentsStaySeparate() {
        List<FactSnapshot> facts = List.of(
                fact("a1", FactType.MEDICATION_NAME, "g1", "Metformin", "Metformin", "doc-1", FactStatus.UNVERIFIED),
                fact("a2", FactType.DOSE, "g1", "250 mg", "250 mg", "doc-1", FactStatus.UNVERIFIED),
                fact("b1", FactType.MEDICATION_NAME, "g2", "Metformin", "Metformin", "doc-2", FactStatus.UNVERIFIED),
                fact("b2", FactType.DOSE, "g2", "500 mg", "500 mg", "doc-2", FactStatus.UNVERIFIED));
        Result r = MedicationEntryAssembler.assemble(facts);
        assertEquals(2, r.entries().size());
        assertEquals(List.of("doc-1"), r.entries().get(0).documentIds());
        assertEquals(List.of("doc-2"), r.entries().get(1).documentIds());
        assertEquals(r.entries().get(0).normalizedName().value(), r.entries().get(1).normalizedName().value());
    }

    @Test
    void multipleMedicationsDoNotMix() {
        List<FactSnapshot> facts = List.of(
                fact("a1", FactType.MEDICATION_NAME, "g1", "Metformin"), fact("a2", FactType.DOSE, "g1", "500 mg"),
                fact("b1", FactType.MEDICATION_NAME, "g2", "Atorvastatin"), fact("b2", FactType.DOSE, "g2", "1 g"));
        Result r = MedicationEntryAssembler.assemble(facts);
        assertEquals("metformin", r.entries().get(0).normalizedName().value());
        assertEquals("500 mg", r.entries().get(0).dose().value().canonical());
        assertEquals("atorvastatin", r.entries().get(1).normalizedName().value());
        assertEquals("1 g", r.entries().get(1).dose().value().canonical());
    }

    @Test
    void interpretationUsesTheRecordedCurrentValueAndKeepsTheOriginalExtraction() {
        FactSnapshot corrected = fact("d", FactType.DOSE, "g", "50 mg", "500 mg", "doc-1", FactStatus.UNVERIFIED);
        MedicationEntry e = MedicationEntryAssembler.assemble(List.of(corrected)).entries().get(0);
        assertEquals("500 mg", e.dose().value().canonical()); // recorded (current) value
        FactSnapshot same = e.single(FactType.DOSE).orElseThrow();
        assertEquals("50 mg", same.extractedValue()); // original extraction untouched and reachable
        assertSame(corrected, same);
        assertEquals("evidence d", same.evidence().text());
        assertEquals(3, same.version());
    }

    @Test
    void nameNormalisationOnlyFoldsCaseWhitespaceAndUnicode() {
        assertEquals("metformin hydrochloride", name("  METFORMIN\u00A0\u00A0Hydrochloride "));
        assertEquals("metformin", name("Metformin\u200B")); // invisible character
        assertEquals("metformin", name("\uFF2D\uFF45\uFF54\uFF46\uFF4F\uFF52\uFF4D\uFF49\uFF4E")); // full-width letters
        // different spellings and brand/generic names are NOT unified
        assertNotEquals(name("Metformin"), name("Glucophage"));
        assertNotEquals(name("Metformin"), name("Metforman"));
        assertNotEquals(name("Metformin HCl"), name("Metformin"));
        assertEquals("name_empty", MedicationEntryAssembler.assemble(List.of(
                fact("n", FactType.MEDICATION_NAME, "g", "\u200B "))).entries().get(0).normalizedName().reason());
    }

    private static String name(String value) {
        return MedicationEntryAssembler.assemble(List.of(fact("n", FactType.MEDICATION_NAME, "g", value)))
                .entries().get(0).normalizedName().value();
    }

    @Test
    void rejectedAndApprovedFactsAreAllAssembled_policyBelongsToTheRules() {
        FactSnapshot rejected = fact("d", FactType.DOSE, "g", "500 mg", "500 mg", "doc-1", FactStatus.REJECTED);
        FactSnapshot approved = fact("n", FactType.MEDICATION_NAME, "g", "Metformin", "Metformin", "doc-1", FactStatus.APPROVED);
        MedicationEntry e = MedicationEntryAssembler.assemble(List.of(rejected, approved)).entries().get(0);
        assertEquals(FactStatus.REJECTED, e.single(FactType.DOSE).orElseThrow().status());
        assertEquals(FactStatus.APPROVED, e.single(FactType.MEDICATION_NAME).orElseThrow().status());
    }

    @Test
    void unparseableValuesKeepTheirReasonOnTheEntry() {
        List<FactSnapshot> facts = List.of(fact("d", FactType.DOSE, "g", "5-10 mg"),
                fact("f", FactType.FREQUENCY, "g", "OD"), fact("u", FactType.DURATION, "g", "a few days"),
                fact("r", FactType.ROUTE, "g", "SQ"));
        MedicationEntry e = MedicationEntryAssembler.assemble(facts).entries().get(0);
        assertEquals("range_not_supported", e.dose().reason());
        assertEquals("ambiguous_abbreviation", e.frequency().reason());
        assertEquals("unsupported_duration", e.duration().reason());
        assertEquals("ambiguous_abbreviation", e.route().reason());
    }

    @Test
    void assemblyIsDeterministicAndIndependentOfInputOrder() {
        List<FactSnapshot> facts = new ArrayList<>(fullEntry("g2", "b"));
        facts.addAll(fullEntry("g1", "a"));
        facts.add(fact("z", FactType.DOSE, null, "1 mg"));
        facts.add(fact("a-late", FactType.DOSE, null, "2 mg"));
        Result expected = MedicationEntryAssembler.assemble(facts);
        for (int seed = 0; seed < 10; seed++) {
            List<FactSnapshot> shuffled = new ArrayList<>(facts);
            Collections.shuffle(shuffled, new Random(seed));
            Result r = MedicationEntryAssembler.assemble(shuffled);
            assertEquals(ids(expected), ids(r));
        }
        assertEquals(List.of("g1", "g2"), expected.entries().stream().map(MedicationEntry::groupId).toList());
        assertEquals(List.of("a-late", "z"), expected.unassigned().stream().map(u -> u.fact().factId()).toList());
    }

    private static List<String> ids(Result r) {
        List<String> out = new ArrayList<>();
        r.entries().forEach(e -> {
            out.add(e.groupId());
            e.allFacts().forEach(f -> out.add(f.factId()));
        });
        r.unassigned().forEach(u -> out.add("U:" + u.fact().factId()));
        return out;
    }
}
