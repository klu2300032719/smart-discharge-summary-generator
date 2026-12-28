package com.example.discharge.ledger.ocr;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Turns an uploaded document into page texts, page by page.
 *  - PDF page with a real text layer  -> that text (engine "pdfbox-text", no OCR confidence)
 *  - PDF page without text (scanned)  -> rendered with PDFBox, then OCR
 *  - image                            -> a single page, OCR
 */
@Component
public class DocumentTextExtractor {

    public enum Kind { PDF, IMAGE }

    /** A failure that is recorded on the document (never thrown to hide a bad read). */
    public static class ExtractionFailure extends RuntimeException {
        public ExtractionFailure(String message, Throwable cause) { super(message, cause); }
        public ExtractionFailure(String message) { super(message); }
    }

    static final String PDF_TEXT_ENGINE = "pdfbox-text";
    static final int MIN_TEXT_LAYER_CHARS = 20;
    static final long MAX_PIXELS = 40_000_000L;

    private final PageOcrEngine ocr;
    private final int maxPages;
    private final int dpi;

    public DocumentTextExtractor(PageOcrEngine ocr,
                                 @Value("${app.ledger.max-pages:30}") int maxPages,
                                 @Value("${app.ledger.pdf-render-dpi:300}") int dpi) {
        this.ocr = ocr;
        this.maxPages = maxPages;
        this.dpi = dpi;
    }

    /** Detect the format from the file signature (the declared content type is not trusted). */
    public static Kind detect(byte[] b) {
        if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return Kind.PDF;
        boolean png = b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        boolean jpg = b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
        boolean bmp = b.length > 2 && b[0] == 'B' && b[1] == 'M';
        boolean gif = b.length > 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F';
        boolean tif = b.length > 4 && ((b[0] == 'I' && b[1] == 'I' && b[2] == 42 && b[3] == 0)
                || (b[0] == 'M' && b[1] == 'M' && b[2] == 0 && b[3] == 42));
        return (png || jpg || bmp || gif || tif) ? Kind.IMAGE : null;
    }

    public List<OcrPage> extract(byte[] bytes, Kind kind, String languages) {
        return kind == Kind.PDF ? fromPdf(bytes, languages) : fromImage(bytes, languages);
    }

    private List<OcrPage> fromImage(byte[] bytes, String languages) {
        BufferedImage img;
        try {
            img = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new ExtractionFailure("The image could not be decoded.", e);
        }
        if (img == null) throw new ExtractionFailure("The image format is not supported.");
        checkSize(img);
        return List.of(ocr.read(img, languages));
    }

    private List<OcrPage> fromPdf(byte[] bytes, String languages) {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            int n = doc.getNumberOfPages();
            if (n == 0) throw new ExtractionFailure("The PDF has no pages.");
            if (n > maxPages) throw new ExtractionFailure("The PDF has " + n + " pages; the limit is " + maxPages + ".");
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setLineSeparator("\n");
            PDFRenderer renderer = new PDFRenderer(doc);
            List<OcrPage> pages = new ArrayList<>();
            for (int i = 1; i <= n; i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                String layer = stripper.getText(doc).strip();
                if (layer.replaceAll("\\s", "").length() >= MIN_TEXT_LAYER_CHARS) {
                    pages.add(new OcrPage(layer, null, List.of(), PDF_TEXT_ENGINE));
                } else {
                    BufferedImage img = renderer.renderImageWithDPI(i - 1, dpi, ImageType.GRAY);
                    checkSize(img);
                    pages.add(ocr.read(img, languages));
                }
            }
            return pages;
        } catch (InvalidPasswordException e) {
            throw new ExtractionFailure("The PDF is encrypted/password protected.", e);
        } catch (IOException e) {
            throw new ExtractionFailure("The PDF could not be read.", e);
        }
    }

    private static void checkSize(BufferedImage img) {
        if ((long) img.getWidth() * img.getHeight() > MAX_PIXELS) {
            throw new ExtractionFailure("The image is too large to process.");
        }
    }
}
