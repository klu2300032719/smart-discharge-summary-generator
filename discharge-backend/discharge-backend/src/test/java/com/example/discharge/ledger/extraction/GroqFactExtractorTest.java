package com.example.discharge.ledger.extraction;

import static com.example.discharge.ledger.extraction.ExtractionResponseParserTest.doc;
import static com.example.discharge.ledger.extraction.ExtractionResponseParserTest.item;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The LLM is replaced by a scripted fake: no network, no real data. */
class GroqFactExtractorTest {

    static class ScriptedLlm implements LlmClient {
        final List<String> answers;
        final List<String> prompts = new ArrayList<>();
        ScriptedLlm(String... answers) { this.answers = new ArrayList<>(List.of(answers)); }
        @Override public String complete(String system, String user) {
            prompts.add(user);
            return answers.remove(0);
        }
    }

    private GroqFactExtractor extractor(LlmClient llm) {
        return new GroqFactExtractor(llm, new ExtractionResponseParser(), "test-model");
    }

    @Test
    void metadataIsDeclaredAndExtractorIsExternal() {
        var e = extractor(new ScriptedLlm());
        assertEquals("groq-llm", e.id());
        assertEquals("extract-v1", e.promptVersion());
        assertEquals("ledger-extraction/1.0", e.schemaVersion());
        assertTrue(e.isExternal());
    }

    @Test
    void invalidAnswerGetsOneRepairAttempt() {
        var llm = new ScriptedLlm("garbage", doc(item("Fever", "Dx: Fever", 1), "", ""));
        var out = extractor(llm).extract(List.of(new PageText(1, "Dx: Fever")));
        assertEquals(1, out.facts().size());
        assertEquals(2, llm.prompts.size());
        assertTrue(llm.prompts.get(1).contains("rejected"));
    }

    @Test
    void failsWithoutPartialFactsWhenRepairAlsoFails() {
        var llm = new ScriptedLlm(doc(item("Fever", "Dx: Fever", 1), "", ""), "garbage", "still garbage");
        var pages = List.of(new PageText(1, "Dx: Fever"), new PageText(2, "Page two"));
        var ex = assertThrows(ExtractionException.class, () -> extractor(llm).extract(pages));
        assertNotNull(ex.getRawResponse());
        assertTrue(ex.getMessage().contains("Page 2"));
    }

    @Test
    void blankPagesAreNotSentAndMedicationGroupsStayDistinctAcrossPages() {
        String med = "{\"name\":" + item("A", "A", 1) + "}";
        String med2 = "{\"name\":" + item("B", "B", 3) + "}";
        var llm = new ScriptedLlm(doc("", med, ""), doc("", med2, ""));
        var out = extractor(llm).extract(List.of(new PageText(1, "A"), new PageText(2, "   "), new PageText(3, "B")));
        assertEquals(2, llm.prompts.size());
        assertNotEquals(out.facts().get(0).groupKey(), out.facts().get(1).groupKey());
    }
}