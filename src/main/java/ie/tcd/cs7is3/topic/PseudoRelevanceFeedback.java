package ie.tcd.cs7is3.topic;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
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

    // Add news domain stopwords:
    private static final Set<String> NEWS_STOPWORDS = Set.of(
        "said", "say", "says", "year", "years", "percent", "new", "state", "states",
        "government", "reported", "report", "reports", "officials", "official",
        "spokesman", "told", "agency", "department", "company", "companies",
        "million", "billion", "yesterday", "today", "people", "would", "could",
        "time", "first", "last", "also", "one", "two", "three", "united", "country",
        "countries", "presid", "minist"
    );
    // Update default constructor with conservative parameters:
    public PseudoRelevanceFeedback(Analyzer analyzer) {
        this(analyzer, new String[]{"headline", "title", "content"}, 3, 4, 2.0f, 0.20f);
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
     * @throws IOException    If index reading fails.
     * @throws ParseException If parsing expansion clauses fails.
     */
    public PRFResult expandQuery(IndexSearcher searcher, Query initialQuery) throws IOException, ParseException {
        TopDocs topDocs = searcher.search(initialQuery, topKDocs);
        if (topDocs.scoreDocs.length == 0) {
            // No hits to expand from; return original query unmodified
            return new PRFResult(initialQuery, Collections.emptyList());
        }

        IndexReader reader = searcher.getIndexReader();
        int totalDocs = reader.numDocs();

        // 1. Identify words already in the original query
        Set<String> originalQueryTerms = extractTokensFromQuery(initialQuery);

        // 2. Count term frequencies across top-K pseudo-relevant documents
        Map<String, Integer> topKTermFreqs = new HashMap<>();

        for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
            Document doc = searcher.storedFields().document(scoreDoc.doc);
            extractAndCountTerms(doc.get("headline"), topKTermFreqs);
            extractAndCountTerms(doc.get("title"), topKTermFreqs);
            
            // Only extract from the lead paragraph (first 1500 chars) of news content:
            String content = doc.get("content");
            if (content != null) {
                String lead = content.length() > 1500 ? content.substring(0, 1500) : content;
                extractAndCountTerms(lead, topKTermFreqs);
            }
        }

        // 3. Score candidate terms using TF * IDF
        List<ExpandedTerm> scoredTerms = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : topKTermFreqs.entrySet()) {
            String termText = entry.getKey();
            int tf = entry.getValue();

            // Skip terms that were already in the original query or are very short; or are news stopwords
            if (termText.length() < 3 || originalQueryTerms.contains(termText) || NEWS_STOPWORDS.contains(termText)) {
            continue;
            }

            // Estimate document frequency on the primary content field
            int docFreq = reader.docFreq(new Term("content", termText));
            double idf = Math.log((double) (totalDocs + 1) / (docFreq + 1));
            double weight = tf * idf;

            if (weight > 0) {
                scoredTerms.add(new ExpandedTerm(termText, weight));
            }
        }

        // 4. Select top-M terms
        Collections.sort(scoredTerms);
        List<ExpandedTerm> selectedExpansion = scoredTerms.subList(0, Math.min(topMTerms, scoredTerms.size()));

        if (selectedExpansion.isEmpty()) {
            return new PRFResult(initialQuery, Collections.emptyList());
        }

        // 5. Construct Expanded BooleanQuery: (OriginalQuery ^ alpha) + (ExpansionTerms ^ beta)
        BooleanQuery.Builder builder = new BooleanQuery.Builder();

        // Add original query with originalQueryBoost
        builder.add(new BoostQuery(initialQuery, originalQueryBoost), BooleanClause.Occur.SHOULD);

        

        // Build expansion query clause
        StringBuilder expansionClause = new StringBuilder();
        double maxWeight = selectedExpansion.get(0).weight();
        for (ExpandedTerm ext : selectedExpansion) {
            float relativeBoost = (float) (ext.weight() / (maxWeight > 0 ? maxWeight : 1.0));
            expansionClause.append(ext.term()).append("^").append(String.format("%.2f", relativeBoost)).append(" ");
        }

        MultiFieldQueryParser parser = new MultiFieldQueryParser(targetFields, analyzer);
        Query expansionQuery = parser.parse(expansionClause.toString().trim());
        builder.add(new BoostQuery(expansionQuery, expansionTermsBoost), BooleanClause.Occur.SHOULD);

        return new PRFResult(builder.build(), selectedExpansion);
    }

    private void extractAndCountTerms(String text, Map<String, Integer> termFreqs) throws IOException {
        if (text == null || text.isBlank()) return;

        try (TokenStream stream = analyzer.tokenStream("content", text)) {
            CharTermAttribute termAtt = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                String term = termAtt.toString().toLowerCase();
                termFreqs.merge(term, 1, Integer::sum);
            }
            stream.end();
        }
    }

    private Set<String> extractTokensFromQuery(Query query) {
        Set<String> terms = new HashSet<>();
        // Query toString gives approximate words
        String[] words = query.toString().replaceAll("[^a-zA-Z0-9\\s]", " ").split("\\s+");
        for (String w : words) {
            if (w.length() >= 3) {
                terms.add(w.toLowerCase());
            }
        }
        return terms;
    }
}
