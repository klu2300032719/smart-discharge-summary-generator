package com.example.discharge.ledger.ocr;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import net.sourceforge.tess4j.ITessAPI;
import net.sourceforge.tess4j.Tesseract;
import net.sourceforge.tess4j.Word;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Local Tesseract OCR (Tess4J) that keeps line-level confidence.
 * The page text is rebuilt from Tesseract's text lines so that every character offset can be mapped
 * back to a line and therefore to an OCR confidence.
 */
@Component
public class TesseractPageOcr implements PageOcrEngine {

    private final Path tessdata;

    public TesseractPageOcr(@Value("${app.ocr.tessdata-path:C:/Program Files/Tesseract-OCR/tessdata}") String tessdataPath) {
        this.tessdata = Paths.get(tessdataPath);
    }

    @Override
    public String engineName() {
        return "tesseract(tess4j-5.4.0)";
    }

    @Override
    public boolean supports(String languages) {
        if (languages == null || languages.isBlank()) return false;
        for (String code : languages.split("\\+")) {
            if (!Files.isRegularFile(tessdata.resolve(code + ".traineddata"))) return false;
        }
        return true;
    }

    @Override
    public OcrPage read(BufferedImage image, String languages) {
        Tesseract t = new Tesseract();
        t.setDatapath(tessdata.toString());
        t.setLanguage(languages);
        List<Word> lines = t.getWords(image, ITessAPI.TessPageIteratorLevel.RIL_TEXTLINE);

        StringBuilder text = new StringBuilder();
        List<OcrPage.LineSpan> spans = new ArrayList<>();
        double weighted = 0;
        int chars = 0;
        for (Word w : lines) {
            String line = w.getText() == null ? "" : w.getText().strip();
            if (line.isEmpty()) continue;
            if (text.length() > 0) text.append('\n');
            int start = text.length();
            text.append(line);
            spans.add(new OcrPage.LineSpan(start, text.length(), w.getConfidence()));
            weighted += w.getConfidence() * line.length();
            chars += line.length();
        }
        Double mean = chars == 0 ? null : weighted / chars;
        return new OcrPage(text.toString(), mean, spans, engineName());
    }
}