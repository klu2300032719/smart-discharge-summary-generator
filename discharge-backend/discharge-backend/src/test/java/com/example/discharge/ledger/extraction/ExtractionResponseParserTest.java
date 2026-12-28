package com.example.discharge.ledger.extraction;

import static org.junit.jupiter.api.Assertions.*;

import com.example.discharge.ledger.domain.FactType;
import com.example.discharge.ledger.extraction.ExtractionResponseParser.InvalidResponseException;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExtractionResponseParserTest {

    private final ExtractionResponseParser parser = new ExtractionResponseParser();

    static String item(String value, String evidence, int page) {
        return "{\"value\":\"" + value + "\",\"evidence\":\"" + evidence + "\",\"page\":" + page + "}";
    }

    static String doc(String diagnoses, String medications, String allergies) {
        return "{\"schema_version\":\"1.0\",\"diagnoses\":[" + diagnoses + "],\"medications\":[" + medications
                + "],\"allergies\":[" + allergies + "],\"instructions\":[],\"follow_ups\":[]}";
    }

    @Test
    void validResponseBecomesFactsAndNullFieldsCreateNothing() throws Exception {
        String med = "{\"name\":" + item("Paracetamol", "Tab Paracetamol 500 mg", 1)
                + ",\"dose\":" + item("500 mg", "Tab Paracetamol 500 mg", 1)
                + ",\"frequency\":null,\"duration\":null}";
        List<RawFact> facts = parser.parse(doc(item("Fever", "Dx: Fever", 1), med, ""), 1);

        assertEquals(3, facts.size());
        assertTrue(facts.stream().noneMatch(f -> f.type() == FactType.FREQUENCY || f.type() == FactType.ALLERGY));
        var name = facts.stream().filter(f -> f.type() == FactType.MEDICATION_NAME).findFirst().orElseThrow();
        var dose = facts.stream().filter(f -> f.type() == FactType.DOSE).findFirst().orElseThrow();
        assertEquals(name.groupKey(), dose.groupKey());
    }

    @Test
    void emptyAllergiesMeansNothingIsCreated_notNoKnownAllergies() throws Exception {
        assertTrue(parser.parse(doc("", "", ""), 1).isEmpty());
    }

    @Test
    void rejectsNonJsonTrailingTextAndMarkdownFences() {
        assertThrows(InvalidResponseException.class, () -> parser.parse("not json", 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse(doc("", "", "") + " thanks!", 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse("```json\n" + doc("", "", "") + "\n```", 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse("", 1));
    }

    @Test
    void rejectsUnknownAndMissingProperties() {
        assertThrows(InvalidResponseException.class, () -> parser.parse(
                doc("", "", "").replace("\"follow_ups\":[]", "\"follow_ups\":[],\"advice\":[]"), 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse(
                "{\"schema_version\":\"1.0\",\"diagnoses\":[]}", 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse(
                doc("", "", "").replace("\"1.0\"", "\"2.0\""), 1));
    }

    @Test
    void rejectsItemsWithMissingEvidenceWrongTypesOrOutOfRangeConfidence() {
        assertThrows(InvalidResponseException.class, () -> parser.parse(
                doc("{\"value\":\"Fever\",\"page\":1}", "", ""), 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse(
                doc("{\"value\":\"Fever\",\"evidence\":\"Fever\",\"page\":\"1\"}", "", ""), 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse(
                doc("{\"value\":\"Fever\",\"evidence\":\"Fever\",\"page\":1,\"confidence\":1.5}", "", ""), 1));
        assertThrows(InvalidResponseException.class, () -> parser.parse(
                doc("{\"value\":\"  \",\"evidence\":\"Fever\",\"page\":1}", "", ""), 1));
    }

    @Test
    void rejectsPageNumberThatIsNotThePageSent() {
        assertThrows(InvalidResponseException.class, () -> parser.parse(doc(item("Fever", "Fever", 2), "", ""), 1));
    }

    @Test
    void rejectsDuplicateKeys() {
        String dup = "{\"schema_version\":\"1.0\",\"schema_version\":\"1.0\",\"diagnoses\":[],\"medications\":[],"
                + "\"allergies\":[],\"instructions\":[],\"follow_ups\":[]}";
        assertThrows(InvalidResponseException.class, () -> parser.parse(dup, 1));
    }

    @Test
    void extractorConfidenceIsKeptButOnlyAsAnExtractorSignal() throws Exception {
        var f = parser.parse(doc("{\"value\":\"Fever\",\"evidence\":\"Fever\",\"page\":1,\"confidence\":0.4}", "", ""), 1);
        assertEquals(0.4, f.get(0).confidence());
    }
}