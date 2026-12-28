package com.example.discharge.ledger.verification.eval;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Reads and writes fixtures. Output always uses LF line endings so it is identical on every OS. */
public final class EvalCaseIO {

    public static final JsonMapper MAPPER = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

    public record IndexEntry(String caseId, String scenario, String category, String file, String sha256) {}

    public record Index(String formatVersion, long seed, List<IndexEntry> cases) {}

    private EvalCaseIO() {}

    public static String toJson(Object value) {
        return normalize(MAPPER.writeValueAsString(value)) + "\n";
    }

    public static String normalize(String text) {
        return text.replace("\r\n", "\n");
    }

    public static String fileName(EvalCase c) {
        return c.scenario() + ".json";
    }

    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalize(text).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** All files of a generated fixture set, by relative name: one per case plus index.json. */
    public static Map<String, String> render(long seed, List<EvalCase> cases) {
        Map<String, String> files = new TreeMap<>();
        List<IndexEntry> entries = new java.util.ArrayList<>();
        for (EvalCase c : cases) {
            String json = toJson(c);
            files.put(fileName(c), json);
            entries.add(new IndexEntry(c.caseId(), c.scenario(), c.category(), fileName(c), sha256(json)));
        }
        files.put("index.json", toJson(new Index(SyntheticCaseGenerator.FORMAT_VERSION, seed, entries)));
        return files;
    }

    public static void write(Path dir, Map<String, String> files) throws IOException {
        Files.createDirectories(dir);
        for (Map.Entry<String, String> f : files.entrySet()) {
            Files.writeString(dir.resolve(f.getKey()), f.getValue(), StandardCharsets.UTF_8);
        }
    }

    public static String read(Path file) throws IOException {
        return normalize(Files.readString(file, StandardCharsets.UTF_8));
    }
}
