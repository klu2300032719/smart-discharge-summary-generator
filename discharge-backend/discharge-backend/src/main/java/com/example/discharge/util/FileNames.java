package com.example.discharge.util;

import java.nio.file.Path;

/**
 * Safe file-name handling for generated PDFs. Prevents path traversal and
 * keeps the legacy "discharge_&lt;name&gt;.pdf" naming scheme.
 */
public final class FileNames {

    private FileNames() {}

    /** Same character stripping the service applies to patient names before saving. */
    private static String stripMarkup(String s) {
        if (s == null) return "";
        return s.replace("**", "").replace("*", "").replace("#", "")
                .replace("`", "").replace("_", "").replace("+", "").trim();
    }

    /** Reduce a patient name to characters that are safe inside a file name. */
    public static String safeName(String patientName) {
        String cleaned = stripMarkup(patientName);
        // keep letters (any script), digits, space, dot, hyphen; replace everything else
        cleaned = cleaned.replaceAll("[^\\p{L}\\p{N}\\p{M} .-]", "-");
        cleaned = cleaned.replace("..", "-");
        cleaned = cleaned.replaceAll("^[. ]+|[. ]+$", "");
        return cleaned.isEmpty() ? "Patient" : cleaned;
    }

    public static String pdfFileName(String patientName) {
        return "discharge_" + safeName(patientName) + ".pdf";
    }

    /**
     * Resolve the PDF path inside baseDir, guaranteeing the result cannot
     * escape baseDir.
     */
    public static Path resolvePdf(Path baseDir, String patientName) {
        Path base = baseDir.toAbsolutePath().normalize();
        Path resolved = base.resolve(pdfFileName(patientName)).normalize();
        if (!resolved.startsWith(base)) {
            throw new IllegalArgumentException("Invalid file name");
        }
        return resolved;
    }
}
