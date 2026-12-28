package com.example.discharge.ledger.service;

import com.example.discharge.ledger.domain.GroundingStatus;
import org.springframework.stereotype.Component;

/**
 * Checks an extractor's claim against the stored OCR text:
 * (1) the quoted evidence really occurs on the stated page, and
 * (2) the extracted value is contained in that evidence.
 * This is a mechanical consistency check; it does NOT make a fact clinically correct.
 */
@Component
public class GroundingVerifier {

    public static final int MAX_EVIDENCE_LENGTH = 300;

    public record Result(GroundingStatus status, Integer start, Integer end, String evidenceText, String detail) {}

    /** @param pageText the stored OCR text of the stated page, or null if the page does not exist */
    public Result verify(String pageText, String value, String evidence) {
        String quote = evidence == null ? "" : evidence.strip();
        if (pageText == null) {
            return new Result(GroundingStatus.PAGE_NOT_FOUND, null, null, quote, "The referenced page does not exist.");
        }
        if (quote.isEmpty()) {
            return new Result(GroundingStatus.EVIDENCE_NOT_FOUND, null, null, quote, "No evidence quote was provided.");
        }
        if (quote.length() > MAX_EVIDENCE_LENGTH) {
            return new Result(GroundingStatus.EVIDENCE_TOO_BROAD, null, null, quote,
                    "Evidence is longer than " + MAX_EVIDENCE_LENGTH + " characters.");
        }

        boolean normalized = false;
        int start = pageText.indexOf(quote);
        int end = start < 0 ? -1 : start + quote.length();
        if (start < 0) {
            int[] span = locateNormalized(pageText, quote);
            if (span == null) {
                return new Result(GroundingStatus.EVIDENCE_NOT_FOUND, null, null, quote,
                        "The quoted evidence does not occur on the page.");
            }
            start = span[0];
            end = span[1];
            normalized = true;
        }

        String actual = pageText.substring(start, end);
        if (!compact(actual).contains(compact(value))) {
            return new Result(GroundingStatus.VALUE_NOT_IN_EVIDENCE, start, end, actual,
                    "The extracted value is not contained in the quoted evidence.");
        }
        return new Result(normalized ? GroundingStatus.GROUNDED_NORMALIZED : GroundingStatus.GROUNDED,
                start, end, actual, null);
    }

    static String compact(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isWhitespace(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /** Whitespace-collapsed, case-insensitive search; returns [start,end) in ORIGINAL offsets. */
    private static int[] locateNormalized(String text, String quote) {
        StringBuilder norm = new StringBuilder(text.length());
        int[] map = new int[text.length()];
        boolean pendingSpace = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                pendingSpace = norm.length() > 0;
                continue;
            }
            if (pendingSpace) {
                map[norm.length()] = i - 1;
                norm.append(' ');
                pendingSpace = false;
            }
            map[norm.length()] = i;
            norm.append(Character.toLowerCase(c));
        }
        String q = collapse(quote);
        if (q.isEmpty()) return null;
        int idx = norm.indexOf(q);
        if (idx < 0) return null;
        return new int[] {map[idx], map[idx + q.length() - 1] + 1};
    }

    private static String collapse(String s) {
        StringBuilder sb = new StringBuilder();
        boolean pending = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                pending = sb.length() > 0;
                continue;
            }
            if (pending) { sb.append(' '); pending = false; }
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }
}