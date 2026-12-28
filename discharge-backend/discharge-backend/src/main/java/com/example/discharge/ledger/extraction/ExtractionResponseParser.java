package com.example.discharge.ledger.extraction;

import com.example.discharge.ledger.domain.FactType;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Validates an AI response against the versioned JSON Schema and converts it to RawFacts.
 * Parsing is strict: trailing text, duplicate keys, unknown properties, wrong types and wrong
 * page numbers are all rejected. A response that fails is never partially used.
 */
@Component
public class ExtractionResponseParser {

    public static final String SCHEMA_VERSION = "ledger-extraction/1.0";
    static final String SCHEMA_RESOURCE = "ledger/extraction-schema-v1.json";

    /** The response is not valid; message lists what is wrong (safe to show to the model for a repair attempt). */
    public static class InvalidResponseException extends Exception {
        public InvalidResponseException(String message) { super(message); }
    }

    private final JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();
    private final Schema schema;

    public ExtractionResponseParser() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(SCHEMA_RESOURCE)) {
            if (in == null) throw new IllegalStateException("Missing schema resource " + SCHEMA_RESOURCE);
            this.schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                    .getSchema(in, InputFormat.JSON);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load extraction schema", e);
        }
    }

    /**
     * @param expectedPage the page whose text was sent to the model; every item must refer to it
     */
    public List<RawFact> parse(String response, int expectedPage) throws InvalidResponseException {
        if (response == null || response.isBlank()) throw new InvalidResponseException("Empty response.");

        JsonNode root;
        try {
            root = mapper.readTree(response);
        } catch (RuntimeException e) {
            throw new InvalidResponseException("The response is not a single valid JSON document.");
        }

        List<Error> errors = schema.validate(root);
        if (!errors.isEmpty()) {
            throw new InvalidResponseException("Schema violations: " + errors.stream().map(Error::getMessage)
                    .limit(8).collect(Collectors.joining("; ")));
        }

        List<RawFact> out = new ArrayList<>();
        addItems(out, root.get("diagnoses"), FactType.DIAGNOSIS, null, expectedPage);
        addItems(out, root.get("allergies"), FactType.ALLERGY, null, expectedPage);
        addItems(out, root.get("instructions"), FactType.INSTRUCTION, null, expectedPage);
        addItems(out, root.get("follow_ups"), FactType.FOLLOW_UP, null, expectedPage);

        int index = 0;
        for (JsonNode med : root.get("medications")) {
            String group = "med-" + index++;
            addItem(out, med.get("name"), FactType.MEDICATION_NAME, group, expectedPage);
            addItem(out, med.get("dose"), FactType.DOSE, group, expectedPage);
            addItem(out, med.get("frequency"), FactType.FREQUENCY, group, expectedPage);
            addItem(out, med.get("duration"), FactType.DURATION, group, expectedPage);
            addItem(out, med.get("route"), FactType.ROUTE, group, expectedPage);
        }
        return out;
    }

    private void addItems(List<RawFact> out, JsonNode array, FactType type, String group, int expectedPage)
            throws InvalidResponseException {
        for (JsonNode item : array) addItem(out, item, type, group, expectedPage);
    }

    private void addItem(List<RawFact> out, JsonNode item, FactType type, String group, int expectedPage)
            throws InvalidResponseException {
        if (item == null || item.isNull() || item.isMissingNode()) return; // not stated: no fact, nothing invented
        String value = item.get("value").asString().strip();
        String evidence = item.get("evidence").asString().strip();
        int page = item.get("page").asInt();
        if (value.isEmpty() || evidence.isEmpty()) {
            throw new InvalidResponseException("Empty value or evidence for " + type + ".");
        }
        if (page != expectedPage) {
            throw new InvalidResponseException("Item for " + type + " refers to page " + page
                    + " but only page " + expectedPage + " was provided.");
        }
        JsonNode c = item.get("confidence");
        Double confidence = (c == null || c.isNull()) ? null : c.asDouble();
        out.add(new RawFact(type, group, value, evidence, page, confidence));
    }
}
