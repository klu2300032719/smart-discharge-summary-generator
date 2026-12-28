package com.example.discharge.ledger.verification.rules.evidence;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, documented, ENGLISH-ONLY check that the evidence asserts the value with the same polarity
 * (affirmed / negated) as the fact does. It is a small lexical variant of the NegEx idea, not a clinical NLP
 * system and not a claim of multilingual support.
 *
 * Method
 *  1. Tokenise value and evidence (lower case, NFKC): words, numbers, and the separators  . ; : ? ! newline  (hard
 *     boundaries) and  ,  (soft boundary).
 *  2. Content tokens = words/numbers that are neither negation cues nor filler words (patient, has, the, of ...).
 *     The content tokens of the value must occur as one contiguous run among the content tokens of the evidence
 *     (this is how "Patient has fever" is located inside "Patient denies fever").
 *  3. The VALUE is negated if it contains a negation cue ("No penicillin allergy").
 *  4. An OCCURRENCE in the evidence is negated if a cue lies inside it, or a "pre" cue (no, not, denies, without,
 *     never, negative for, free of, absence of ...) stands within N tokens BEFORE it, or a "post" cue (negative,
 *     absent, ruled out, not present) within 3 tokens AFTER it, with no hard boundary and no contrast word
 *     (but, however, although, though, except, yet, whereas) in between. Cue phrases that are not negations
 *     ("no change", "no increase", "not only", ...) are ignored.
 *  5. If a cue is separated from the text by a comma, "and" or "or" (list scope), or if the occurrences disagree,
 *     the scope is ambiguous and the result is NOT_ASSESSED, never a guess.
 *
 * Not supported (documented limitations): double negation, uncertainty ("possible", "rule out"), implicit
 * negation ("afebrile"), abbreviations ("c/o", "n/v"), scope across sentences, and every other language.
 */
public final class NegationScope {

    private NegationScope() {}

    public enum Status { MATCH, MISMATCH, NOT_ASSESSED }

    /** @param reason code for NOT_ASSESSED, null otherwise */
    public record Result(Status status, String reason, boolean valueNegated, boolean evidenceNegated) {}

    private static final Set<String> PRE_CUES = Set.of("no", "not", "denies", "denied", "denying", "deny", "without",
            "never", "nil", "neither", "cannot", "dont", "doesnt", "didnt", "isnt", "arent", "wasnt", "werent",
            "hasnt", "havent", "hadnt", "wont", "cant", "couldnt", "shouldnt", "wouldnt");
    private static final Set<String> POST_CUES = Set.of("negative", "absent");
    private static final Set<String> FILLER = Set.of("patient", "pt", "has", "have", "had", "having", "is", "are", "was",
            "were", "be", "been", "the", "a", "an", "with", "of", "for", "to", "in", "on", "at", "and", "or",
            "history", "hx", "reports", "reported", "states", "stated", "known", "any", "that", "this");
    private static final Set<String> CONTRAST = Set.of("but", "however", "although", "though", "except", "yet", "whereas");
    private static final Set<String> LIST_WORDS = Set.of("and", "or");
    private static final Set<String> PSEUDO_SECOND = Set.of("change", "increase", "decrease", "further", "only",
            "certain", "sure", "difficulty");

    private static final Pattern TOKEN = Pattern.compile("[\\p{L}]+(?:'[\\p{L}]+)?|\\d+(?:\\.\\d+)?|[.;:?!,\\n]");

    private enum Kind { WORD, HARD, SOFT }

    private record Tok(String text, Kind kind) {}

    public static Result assess(String value, String evidence, int window) {
        List<Tok> vt = tokenize(value);
        List<Tok> et = tokenize(evidence);

        boolean valueNegated = false;
        List<String> target = new ArrayList<>();
        for (int i = 0; i < vt.size(); i++) {
            Tok t = vt.get(i);
            if (t.kind() != Kind.WORD) continue;
            if (isCue(vt, i)) {
                valueNegated = true;
            } else if (!FILLER.contains(t.text()) && !isCueWord(t.text())) {
                target.add(t.text());
            }
        }
        if (target.isEmpty()) return new Result(Status.NOT_ASSESSED, "no_content_tokens", valueNegated, false);

        // content tokens of the evidence with their positions
        List<Integer> pos = new ArrayList<>();
        List<String> content = new ArrayList<>();
        for (int i = 0; i < et.size(); i++) {
            Tok t = et.get(i);
            if (t.kind() == Kind.WORD && !FILLER.contains(t.text()) && !isCueWord(t.text())) {
                pos.add(i);
                content.add(t.text());
            }
        }
        List<int[]> occurrences = new ArrayList<>();
        for (int s = 0; s + target.size() <= content.size(); s++) {
            if (content.subList(s, s + target.size()).equals(target)) {
                occurrences.add(new int[] {pos.get(s), pos.get(s + target.size() - 1)});
            }
        }
        if (occurrences.isEmpty()) return new Result(Status.NOT_ASSESSED, "target_not_located", valueNegated, false);

        boolean anyNegated = false;
        boolean anyAffirmed = false;
        for (int[] occ : occurrences) {
            Boolean negated = occurrenceNegated(et, occ[0], occ[1], window);
            if (negated == null) {
                return new Result(Status.NOT_ASSESSED, "ambiguous_negation_scope", valueNegated, false);
            }
            if (negated) anyNegated = true; else anyAffirmed = true;
        }
        if (anyNegated && anyAffirmed) {
            return new Result(Status.NOT_ASSESSED, "mixed_polarity_occurrences", valueNegated, false);
        }
        boolean evidenceNegated = anyNegated;
        return new Result(evidenceNegated == valueNegated ? Status.MATCH : Status.MISMATCH, null, valueNegated, evidenceNegated);
    }

    /** @return TRUE negated, FALSE affirmed, null if the scope is ambiguous */
    private static Boolean occurrenceNegated(List<Tok> et, int first, int last, int window) {
        for (int i = first; i <= last; i++) {
            if (et.get(i).kind() == Kind.WORD && isCue(et, i)) return true;
        }
        boolean softSeen = false;
        for (int j = first - 1, steps = 1; j >= 0 && steps <= window; j--, steps++) {
            Tok t = et.get(j);
            if (t.kind() == Kind.HARD) break;
            if (t.kind() == Kind.SOFT || LIST_WORDS.contains(t.text())) {
                softSeen = true;
                continue;
            }
            if (CONTRAST.contains(t.text())) break;
            if (isPreCue(et, j)) return softSeen ? null : Boolean.TRUE;
        }
        for (int j = last + 1, steps = 1; j < et.size() && steps <= 3; j++, steps++) {
            Tok t = et.get(j);
            if (t.kind() != Kind.WORD || CONTRAST.contains(t.text()) || LIST_WORDS.contains(t.text())) break;
            if (isPostCue(et, j)) return Boolean.TRUE;
        }
        return Boolean.FALSE;
    }

    private static boolean isCueWord(String w) {
        return PRE_CUES.contains(w) || POST_CUES.contains(w) || w.equals("free") || w.equals("absence")
                || w.equals("ruled");
    }

    /** any negation cue (pre or post), used to decide whether text is negated or inside the scope. */
    private static boolean isCue(List<Tok> t, int i) {
        return isPreCue(t, i) || isPostCue(t, i);
    }

    private static boolean isPreCue(List<Tok> t, int i) {
        String w = t.get(i).text();
        if (t.get(i).kind() != Kind.WORD) return false;
        if (isPseudo(t, i)) return false;
        if (PRE_CUES.contains(w)) return true;
        if (w.equals("negative")) return nextIs(t, i, "for");
        if (w.equals("free") || w.equals("absence")) return nextIs(t, i, "of");
        return false;
    }

    private static boolean isPostCue(List<Tok> t, int i) {
        String w = t.get(i).text();
        if (t.get(i).kind() != Kind.WORD) return false;
        if (w.equals("negative")) return !nextIs(t, i, "for");
        if (w.equals("absent")) return true;
        if (w.equals("ruled")) return nextIs(t, i, "out");
        if (w.equals("not")) return nextIs(t, i, "present");
        return false;
    }

    private static boolean isPseudo(List<Tok> t, int i) {
        String w = t.get(i).text();
        if (!(w.equals("no") || w.equals("not") || w.equals("without"))) return false;
        return i + 1 < t.size() && t.get(i + 1).kind() == Kind.WORD && PSEUDO_SECOND.contains(t.get(i + 1).text());
    }

    private static boolean nextIs(List<Tok> t, int i, String word) {
        return i + 1 < t.size() && t.get(i + 1).kind() == Kind.WORD && t.get(i + 1).text().equals(word);
    }

    static List<Tok> tokenize(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replace('\u2019', '\'');
        List<Tok> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(n);
        while (m.find()) {
            String t = m.group();
            if (t.equals(",")) {
                out.add(new Tok(t, Kind.SOFT));
            } else if (t.length() == 1 && ".;:?!\n".contains(t)) {
                out.add(new Tok(t, Kind.HARD));
            } else {
                out.add(new Tok(t.replace("'", ""), Kind.WORD));
            }
        }
        return out;
    }
}
