package ie.tcd.cs7is3.topic;

import ie.tcd.cs7is3.index.IndexSchema;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.QueryVisitor;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Advanced Retrieval Technique - Pseudo-Relevance Feedback (PRF / Blind Feedback).
 *
 * <p>Implements Rocchio / Robertson selection feedback:
 * <ol>
 *   <li>Executes initial topic query to retrieve the top-K "pseudo-relevant" documents.</li>
 *   <li>Extracts candidate tokens from top documents using the configured {@link Analyzer}.</li>
 *   <li>Scores candidate terms using term frequency in top-K multiplied by inverse document frequency (TF-IDF):
 *       <pre>Weight(t) = TF(t, TopK) * ln((N + 1) / (DF(t) + 1))</pre>
 *   </li>
 *   <li>Selects the top-M highest-scoring expansion terms.</li>
 *   <li>Constructs a boosted {@link BooleanQuery} combining the original query with expansion terms.</li>
 * </ol>
 *
 * <p>The candidate terms are already analysed (lower-cased, stop-worded, stemmed), so the expansion
 * clauses are built directly as {@link TermQuery}s rather than re-parsed through a QueryParser.
 * This avoids stemming a stem twice and any locale-dependent number formatting of boosts.
 * Needs the searched text fields to be stored ({@link IndexSchema} stores them).
 */
public class PseudoRelevanceFeedback {

    private final Analyzer analyzer;
    private final String[] targetFields;
    private final int topKDocs;
    private final int topMTerms;
    private final float originalQueryBoost;
    private final float expansionTermsBoost;

    public record ExpandedTerm(String term, double weight) implements Comparable<ExpandedTerm> {
        @Override
        public int compareTo(ExpandedTerm o) {
            return Double.compare(o.weight, this.weight); // descending
        }
    }

    public record PRFResult(Query expandedQuery, List<ExpandedTerm> expansionTerms) {}

    public PseudoRelevanceFeedback(Analyzer analyzer) {
        this(analyzer, IndexSchema.SEARCH_FIELDS, 5, 8, 1.0f, 0.5f);
    }

    public PseudoRelevanceFeedback(
            Analyzer analyzer,
            String[] targetFields,
            int topKDocs,
            int topMTerms,
            float originalQueryBoost,
            float expansionTermsBoost) {
        this.analyzer = analyzer;
        this.targetFields = targetFields;
        this.topKDocs = topKDocs;
        this.topMTerms = topMTerms;
        this.originalQueryBoost = originalQueryBoost;
        this.expansionTermsBoost = expansionTermsBoost;
    }

    /**
     * Expands an initial query using Pseudo-Relevance Feedback.
     *
     * @param searcher     The Lucene IndexSearcher to query.
     * @param initialQuery The baseline topic query.
     * @return PRFResult containing the expanded query and the list of selected terms.
     * @throws IOException If index reading fails.
     */
    public PRFResult expandQuery(IndexSearcher searcher, Query initialQuery) throws IOException {
        TopDocs topDocs = searcher.search(initialQuery, topKDocs);
        if (topDocs.scoreDocs.length == 0) {
            // No hits to expand from; return original query unmodified
            return new PRFResult(initialQuery, Collections.emptyList());
        }

        IndexReader reader = searcher.getIndexReader();
        int totalDocs = reader.numDocs();

        // 1. Identify terms already in the original query
        Set<String> originalQueryTerms = extractTermsFromQuery(initialQuery);

        // 2. Count term frequencies across top-K pseudo-relevant documents
        Map<String, Integer> topKTermFreqs = new HashMap<>();
        StoredFields storedFields = searcher.storedFields();
        for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
            Document doc = storedFields.document(scoreDoc.doc);
            for (String field : targetFields) {
                extractAndCountTerms(field, doc.get(field), topKTermFreqs);
            }
        }

        // 3. Score candidate terms using TF * IDF
        List<ExpandedTerm> scoredTerms = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : topKTermFreqs.entrySet()) {
            String termText = entry.getKey();
            int tf = entry.getValue();

            // Skip terms that were already in the original query or are very short
            if (termText.length() < 3 || originalQueryTerms.contains(termText)) {
                continue;
            }

            // Estimate document frequency on the primary content field
            int docFreq = reader.docFreq(new Term(IndexSchema.CONTENT, termText));
            double idf = Math.log((double) (totalDocs + 1) / (docFreq + 1));
            double weight = tf * idf;

            if (weight > 0) {
                scoredTerms.add(new ExpandedTerm(termText, weight));
            }
        }

        // 4. Select top-M terms
        Collections.sort(scoredTerms);
        List<ExpandedTerm> selectedExpansion =
                List.copyOf(scoredTerms.subList(0, Math.min(topMTerms, scoredTerms.size())));

        if (selectedExpansion.isEmpty()) {
            return new PRFResult(initialQuery, Collections.emptyList());
        }

        // 5. Construct Expanded BooleanQuery: (OriginalQuery ^ alpha) + (ExpansionTerms ^ beta)
        BooleanQuery.Builder builder = new BooleanQuery.Builder();
        builder.add(new BoostQuery(initialQuery, originalQueryBoost), BooleanClause.Occur.SHOULD);

        // Each expansion term is searched in every target field, weighted relative to the best term
        BooleanQuery.Builder expansion = new BooleanQuery.Builder();
        double maxWeight = selectedExpansion.get(0).weight();
        for (ExpandedTerm ext : selectedExpansion) {
            float relativeBoost = (float) (ext.weight() / (maxWeight > 0 ? maxWeight : 1.0));
            for (String field : targetFields) {
                expansion.add(new BoostQuery(new TermQuery(new Term(field, ext.term())), relativeBoost),
                        BooleanClause.Occur.SHOULD);
            }
        }
        builder.add(new BoostQuery(expansion.build(), expansionTermsBoost), BooleanClause.Occur.SHOULD);

        return new PRFResult(builder.build(), selectedExpansion);
    }

    private void extractAndCountTerms(String field, String text, Map<String, Integer> termFreqs) throws IOException {
        if (text == null || text.isBlank()) return;

        try (TokenStream stream = analyzer.tokenStream(field, text)) {
            CharTermAttribute termAtt = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                termFreqs.merge(termAtt.toString(), 1, Integer::sum);
            }
            stream.end();
        }
    }

    /** The analysed terms of the original query, whatever field they target. */
    private static Set<String> extractTermsFromQuery(Query query) {
        Set<Term> terms = new HashSet<>();
        query.visit(QueryVisitor.termCollector(terms));
        Set<String> texts = new HashSet<>();
        for (Term t : terms) {
            texts.add(t.text());
        }
        return texts;
    }
}
