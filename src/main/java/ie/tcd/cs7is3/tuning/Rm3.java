package ie.tcd.cs7is3.tuning;

import ie.tcd.cs7is3.index.IndexSchema;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RM3 pseudo-relevance feedback (Lavrenko and Croft relevance model, interpolated with the original query),
 * the standard feedback method for TREC news collections.
 *
 * <ol>
 *   <li>Retrieve the top {@code fbDocs} documents for the original query.</li>
 *   <li>Relevance model: P(t|R) = sum over feedback documents D of w(D) * tf(t,D)/|D|, where w(D) is the
 *       document's retrieval score normalised over the feedback set.</li>
 *   <li>Keep the {@code fbTerms} best terms that occur in at least {@code minDocs} feedback documents, drop
 *       numbers and one-letter tokens, and normalise them to sum to 1.</li>
 *   <li>Final weight = origWeight * P(t|Q) + (1 - origWeight) * P(t|R), with the original query also
 *       normalised to sum to 1.</li>
 * </ol>
 * Feedback documents are re-analysed from the stored {@code content} field (headline + text) with the index
 * analyzer, so expansion terms are exactly the indexed (stemmed) terms.
 */
public final class Rm3 {

    /** Very long documents (some FR94 notices exceed 100k tokens) are cut for speed. */
    private static final int MAX_TOKENS_PER_DOC = 20_000;

    private static final java.util.Set<String> CONTENT_ONLY = java.util.Set.of(IndexSchema.CONTENT);

    private final QueryBuilder builder;

    public Rm3(QueryBuilder builder) {
        this.builder = builder;
    }

    public Map<String, Double> expand(IndexSearcher searcher, Query initialQuery, Map<String, Double> original,
                                      RunConfig c) throws IOException {
        ScoreDoc[] top = searcher.search(initialQuery, c.fbDocs()).scoreDocs;
        if (top.length == 0) return original;

        double scoreSum = 0;
        for (ScoreDoc sd : top) scoreSum += Math.max(sd.score, 0f);
        if (scoreSum <= 0) return original;

        StoredFields stored = searcher.storedFields();
        Map<String, Double> rm = new HashMap<>();
        Map<String, Integer> docFreq = new HashMap<>();
        for (ScoreDoc sd : top) {
            Document doc = stored.document(sd.doc, CONTENT_ONLY);
            String text = nullToEmpty(doc.get(IndexSchema.CONTENT));   // content already starts with the headline
            List<String> tokens = builder.analyze(text, MAX_TOKENS_PER_DOC);
            if (tokens.isEmpty()) continue;
            Map<String, Integer> tf = new HashMap<>();
            for (String t : tokens) tf.merge(t, 1, Integer::sum);
            double docWeight = Math.max(sd.score, 0f) / scoreSum;
            double len = tokens.size();
            for (Map.Entry<String, Integer> e : tf.entrySet()) {
                rm.merge(e.getKey(), docWeight * e.getValue() / len, Double::sum);
                docFreq.merge(e.getKey(), 1, Integer::sum);
            }
        }

        List<Map.Entry<String, Double>> candidates = new ArrayList<>();
        for (Map.Entry<String, Double> e : rm.entrySet()) {
            String t = e.getKey();
            if (t.length() < 2 || !Character.isLetter(t.charAt(0))) continue;   // numbers, dates, codes
            if (docFreq.getOrDefault(t, 0) < c.minDocs()) continue;
            candidates.add(e);
        }
        candidates.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        List<Map.Entry<String, Double>> selected = candidates.subList(0, Math.min(c.fbTerms(), candidates.size()));
        if (selected.isEmpty()) return original;

        double rmSum = selected.stream().mapToDouble(Map.Entry::getValue).sum();
        double origSum = original.values().stream().mapToDouble(Double::doubleValue).sum();

        Map<String, Double> combined = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : original.entrySet()) {
            combined.merge(e.getKey(), c.origWeight() * e.getValue() / origSum, Double::sum);
        }
        for (Map.Entry<String, Double> e : selected) {
            combined.merge(e.getKey(), (1 - c.origWeight()) * e.getValue() / rmSum, Double::sum);
        }
        return combined;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
