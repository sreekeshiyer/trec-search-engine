package ie.tcd.cs7is3.topic;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Intelligent filter for TREC topic narrative sections.
 *
 * <p>In the TREC-8 benchmark (Topics 401-450), assessors wrote narratives
 * that heavily specify what is <b>NOT</b> relevant (e.g. <i>"the mere mention of...
 * is not relevant"</i>, <i>"documents discussing... are irrelevant"</i>).
 * Naively feeding raw narrative text into Lucene introduces negative vocabulary
 * that retrieves false positives and drops MAP.
 *
 * <p>This filter splits narratives into individual sentences, discards negative
 * exclusion statements, and cleans assessor boilerplate from positive statements.
 */
public class NarrativeFilter {

    private static final List<String> NEGATIVE_MARKERS = List.of(
            "not relevant",
            "is not relevant",
            "are not relevant",
            "will not be relevant",
            "are irrelevant",
            "is irrelevant",
            "unrelated",
            "not of interest",
            "are not of interest",
            "not pertinent",
            "without specifying",
            "unless"
    );

    private static final List<Pattern> BOILERPLATE_PATTERNS = List.of(
            Pattern.compile("(?i)^\\s*a\\s+relevant\\s+document\\s+(will|must|may|should|could|can)?\\s*(focus\\s+on|discuss|contain|identify|include|provide|show|cite)?\\s*"),
            Pattern.compile("(?i)^\\s*relevant\\s+documents\\s+(will|must|may|should)?\\s*(contain|discuss|provide|show|cite|identify)?\\s*"),
            Pattern.compile("(?i)^\\s*to\\s+be\\s+relevant,\\s*(a\\s+document\\s+must)?\\s*"),
            Pattern.compile("(?i)^\\s*relevant\\s+items\\s+(include|contain)?\\s*"),
            Pattern.compile("(?i)^\\s*any\\s+discussion\\s+of\\s*"),
            Pattern.compile("(?i)^\\s*documents\\s+(describing|discussing|mentioning|pertaining\\s+to)\\s*"),
            Pattern.compile("(?i)\\s+(are|is)\\s+(also\\s+)?relevant\\.?$")
    );

    /**
     * Filters a narrative string to extract only positive, informative clauses.
     *
     * @param rawNarrative The raw text from the &lt;narr&gt; tag.
     * @return Cleaned string containing only positive informative sentences.
     */
    public static String extractPositiveInformation(String rawNarrative) {
        if (rawNarrative == null || rawNarrative.isBlank()) {
            return "";
        }

        // Normalize all whitespace and hard line-breaks from SGML into single spaces
        String normalized = rawNarrative.replaceAll("\\s+", " ").trim();

        // Split narrative into sentences (by period or semicolon boundaries)
        String[] sentences = normalized.split("(?<=[.;])\\s+");
        List<String> positiveClauses = new ArrayList<>();

        for (String sentence : sentences) {
            String trimmed = sentence.trim();
            if (trimmed.isEmpty()) continue;

            String lower = trimmed.toLowerCase();

            // Check if sentence contains negative exclusion markers
            boolean isNegative = false;
            for (String marker : NEGATIVE_MARKERS) {
                if (lower.contains(marker)) {
                    isNegative = true;
                    break;
                }
            }

            if (!isNegative) {
                // Strip assessor boilerplate to leave the core subject matter
                String cleaned = trimmed;
                for (Pattern boilerplate : BOILERPLATE_PATTERNS) {
                    cleaned = boilerplate.matcher(cleaned).replaceAll("");
                }
                cleaned = cleaned.trim();
                if (!cleaned.isEmpty()) {
                    positiveClauses.add(cleaned);
                }
            }
        }

        return String.join(" ", positiveClauses);
    }
}