package com.example.discharge.util;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

class FileNamesTest {

    private final Path base = Paths.get(System.getProperty("java.io.tmpdir"), "pdfs");

    @Test
    void keepsNormalNamesUnchanged() {
        assertEquals("discharge_Ravi Kumar.pdf", FileNames.pdfFileName("Ravi Kumar"));
    }

    @Test
    void keepsNonLatinNames() {
        assertEquals("discharge_\u0C30\u0C35\u0C3F.pdf", FileNames.pdfFileName("\u0C30\u0C35\u0C3F")); // Telugu
        assertEquals("discharge_\u0930\u093E\u092E.pdf", FileNames.pdfFileName("\u0930\u093E\u092E")); // Hindi
    }

    @Test
    void traversalAttemptsStayInsideBaseDir() {
        for (String evil : new String[]{"..\\..\\secret", "../../etc/passwd", "a/../../b", "C:\\Windows\\x", ".."}) {
            Path p = FileNames.resolvePdf(base, evil);
            assertTrue(p.startsWith(base.toAbsolutePath().normalize()), evil + " escaped: " + p);
            assertEquals(base.toAbsolutePath().normalize(), p.getParent(), evil);
        }
    }

    @Test
    void blankFallsBackToPatient() {
        assertEquals("discharge_Patient.pdf", FileNames.pdfFileName("  "));
        assertEquals("discharge_Patient.pdf", FileNames.pdfFileName(null));
    }

    @Test
    void isIdempotent() {
        String once = FileNames.safeName("A*B#C/..D");
        assertEquals(once, FileNames.safeName(once));
    }
}
