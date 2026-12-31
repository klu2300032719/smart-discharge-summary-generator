package com.example.discharge.ledger.verification.rules.evidence;

import com.example.discharge.ledger.api.EvidenceSnapshot;
import com.example.discharge.ledger.api.FactSnapshot;
import com.example.discharge.ledger.api.SourcePageSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Independent re-check of where a fact's evidence really is in the immutable source page. It never looks at
 * Module 1's stored grounding status. Pure function of (fact, page, config).
 */
public record EvidenceLocation(Kind kind, List<int[]> exactOccurrences, boolean pageHashMismatch) {

    public enum Kind {
        /** evidence text is empty, blank or a sentinel such as "(none)" */
        NO_TEXT,
        /** the referenced page does not exist */
        NO_PAGE,
        /** stored offsets lie outside the page text */
        OFFSETS_OUT_OF_RANGE,
        /** page text at the stored offsets equals the evidence text exactly */
        EXACT_AT_OFFSETS,
        /** page text at the stored offsets equals the evidence only after whitespace/case normalisation */
        NORMALIZED_AT_OFFSETS,
        /** offsets are stored but the page text there is different; the exact text occurs elsewhere */
        TEXT_ELSEWHERE,
        /** no offsets stored; the exact text occurs on the page */
        UNLOCATED_TEXT_FOUND,
        /** the text cannot be found on the page (exactly, or after normalisation) */
        NOT_FOUND,
        /** the text is found only after whitespace/case normalisation, not at the stored offsets */
        NORMALIZED_ELSEWHERE
    }

    public EvidenceLocation {
        exactOccurrences = List.copyOf(exactOccurrences);
    }

    /** true if the evidence text is really present on the source page (exactly or after normalisation). */
    public boolean textExists() {
        return switch (kind) {
            case EXACT_AT_OFFSETS, NORMALIZED_AT_OFFSETS, TEXT_ELSEWHERE, UNLOCATED_TEXT_FOUND, NORMALIZED_ELSEWHERE -> true;
            case OFFSETS_OUT_OF_RANGE -> !exactOccurrences.isEmpty();
            default -> false;
        };
    }

    public static boolean isSentinelOrEmpty(String text, EvidenceRuleConfig config) {
        if (text == null || text.isBlank()) return true;
        return config.sentinels().contains(text.strip().toLowerCase(Locale.ROOT));
    }

    public static EvidenceLocation locate(FactSnapshot fact, SourcePageSnapshot page, EvidenceRuleConfig config) {
        EvidenceSnapshot ev = fact.evidence();
        if (isSentinelOrEmpty(ev.text(), config)) return new EvidenceLocation(Kind.NO_TEXT, List.of(), false);
        if (page == null) return new EvidenceLocation(Kind.NO_PAGE, List.of(), false);

        boolean hashMismatch = ev.pageContentHash() != null && !ev.pageContentHash().equals(page.contentHash());
        String text = page.text();
        List<int[]> exact = findAll(text, ev.text());

        if (ev.located()) {
            if (ev.end() > text.length()) {
                return new EvidenceLocation(Kind.OFFSETS_OUT_OF_RANGE, exact, hashMismatch);
            }
            String atOffsets = text.substring(ev.start(), ev.end());
            if (atOffsets.equals(ev.text())) return new EvidenceLocation(Kind.EXACT_AT_OFFSETS, exact, hashMismatch);
            if (collapse(atOffsets).equals(collapse(ev.text()))) {
                return new EvidenceLocation(Kind.NORMALIZED_AT_OFFSETS, exact, hashMismatch);
            }
            if (!exact.isEmpty()) return new EvidenceLocation(Kind.TEXT_ELSEWHERE, exact, hashMismatch);
        } else if (!exact.isEmpty()) {
            return new EvidenceLocation(Kind.UNLOCATED_TEXT_FOUND, exact, hashMismatch);
        }
        if (collapse(text).contains(collapse(ev.text()))) {
            return new EvidenceLocation(Kind.NORMALIZED_ELSEWHERE, exact, hashMismatch);
        }
        return new EvidenceLocation(Kind.NOT_FOUND, exact, hashMismatch);
    }

    /** All non-overlapping occurrences [start,end) of needle in text, in order. */
    public static List<int[]> findAll(String text, String needle) {
        List<int[]> out = new ArrayList<>();
        if (needle.isEmpty()) return out;
        int from = 0;
        int i;
        while ((i = text.indexOf(needle, from)) >= 0) {
            out.add(new int[] {i, i + needle.length()});
            from = i + needle.length();
        }
        return out;
    }

    /** whitespace-collapsed, trimmed, lower-cased form used for tolerant comparison. */
    static String collapse(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        boolean pending = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                pending = sb.length() > 0;
                continue;
            }
            if (pending) {
                sb.append(' ');
                pending = false;
            }
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }
}
