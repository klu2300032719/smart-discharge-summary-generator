package com.example.discharge.ledger.extraction;

import com.example.discharge.ledger.extraction.ExtractionResponseParser.InvalidResponseException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * LLM-based extractor (Groq). One request per page so that page numbers are known, not guessed.
 * Every answer is validated against the JSON Schema; an invalid answer gets exactly one repair
 * attempt, then the whole extraction fails (no partial facts).
 */
@Component
public class GroqFactExtractor implements FactExtractor {

    public static final String ID = "groq-llm";
    public static final String PROMPT_VERSION = "extract-v1";

    static final String SYSTEM_PROMPT = """
            You are a careful clinical documentation extraction tool. You do not give medical advice.
            Read ONE page of text and extract ONLY what is explicitly written on it.

            Rules (strict):
            1. Copy every "value" exactly as written in the text (same spelling, digits, units, language). Never translate, normalise, correct, expand abbreviations or add units.
            2. Every item needs an "evidence" string: an exact, contiguous quote copied from the text (at most 300 characters) that contains the value.
            3. If a detail (dose, frequency, duration, route, ...) is not written, use null for medication fields or leave the item out. NEVER guess, infer or complete missing information.
            4. If allergies are not mentioned, return an empty "allergies" array. Absence of text is NOT "no known allergies". Only extract an allergy statement (including "no known allergies") if it is literally written.
            5. Do not merge or reconcile conflicting statements; extract each as written.
            6. "page" must be the page number given to you. "confidence" is optional (0 to 1) and only your own uncertainty about reading the text.
            7. Answer with ONE JSON object only, no markdown, no commentary, exactly in this shape:
            {"schema_version":"1.0","diagnoses":[{"value":"","evidence":"","page":1}],
             "medications":[{"name":{"value":"","evidence":"","page":1},"dose":null,"frequency":null,"duration":null,"route":null}],
             "allergies":[],"instructions":[],"follow_ups":[]}
            Item shape: {"value": string, "evidence": string, "page": integer, "confidence": number|null}.
            """;

    private final LlmClient llm;
    private final ExtractionResponseParser parser;
    private final String model;
    private final JsonMapper json = JsonMapper.builder().build();

    public GroqFactExtractor(LlmClient llm, ExtractionResponseParser parser,
                             @Value("${app.extraction.groq-model:llama-3.3-70b-versatile}") String model) {
        this.llm = llm;
        this.parser = parser;
        this.model = model;
    }

    @Override public String id() { return ID; }

    @Override public String model() { return model; }

    @Override public String promptVersion() { return PROMPT_VERSION; }

    @Override public String schemaVersion() { return ExtractionResponseParser.SCHEMA_VERSION; }

    @Override public boolean isExternal() { return true; }

    @Override
    public ExtractionOutput extract(List<PageText> pages) {
        List<RawFact> all = new ArrayList<>();
        List<java.util.Map<String, Object>> raw = new ArrayList<>();
        for (PageText page : pages) {
            if (page.text() == null || page.text().isBlank()) continue; // nothing to read, nothing to extract
            String user = "PAGE NUMBER: " + page.pageNo() + "\n--- BEGIN PAGE TEXT ---\n" + page.text()
                    + "\n--- END PAGE TEXT ---";
            String answer = llm.complete(SYSTEM_PROMPT, user);
            List<RawFact> parsed;
            int attempts = 1;
            try {
                parsed = parser.parse(answer, page.pageNo());
            } catch (InvalidResponseException first) {
                attempts = 2;
                String repair = user + "\n\nYour previous answer was rejected: " + first.getMessage()
                        + "\nReturn a corrected JSON object only. Do not add information that is not in the page text.";
                answer = llm.complete(SYSTEM_PROMPT, repair);
                try {
                    parsed = parser.parse(answer, page.pageNo());
                } catch (InvalidResponseException second) {
                    raw.add(java.util.Map.of("page", page.pageNo(), "attempts", attempts, "response", answer));
                    throw new ExtractionException("Page " + page.pageNo()
                            + ": the model's answer is invalid after a repair attempt (" + second.getMessage() + ")",
                            json.writeValueAsString(raw));
                }
            }
            raw.add(java.util.Map.of("page", page.pageNo(), "attempts", attempts, "response", answer));
            all.addAll(rekeyGroups(parsed, page.pageNo()));
        }
        return new ExtractionOutput(all, json.writeValueAsString(raw));
    }

    /** Keep medication group keys unique across pages (med-0 on page 1 must differ from med-0 on page 2). */
    private static List<RawFact> rekeyGroups(List<RawFact> facts, int pageNo) {
        List<RawFact> out = new ArrayList<>();
        for (RawFact f : facts) {
            out.add(f.groupKey() == null ? f
                    : new RawFact(f.type(), "p" + pageNo + "-" + f.groupKey(), f.value(), f.evidence(), f.page(), f.confidence()));
        }
        return out;
    }
}
