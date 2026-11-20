package ie.tcd.cs7is3.topic;

import ie.tcd.cs7is3.index.IndexSchema;
import ie.tcd.cs7is3.model.Topic;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.Query;

import java.util.HashMap;
import java.util.Map;


public class TopicQueryFormulator {

    private final Analyzer analyzer;
    private final String[] targetFields;
    private final Map<String, Float> fieldBoosts;

    public TopicQueryFormulator(Analyzer analyzer) {
        this(analyzer, IndexSchema.SEARCH_FIELDS, createDefaultBoosts());
    }

    public TopicQueryFormulator(Analyzer analyzer, String[] targetFields, Map<String, Float> fieldBoosts) {
        this.analyzer = analyzer;
        this.targetFields = targetFields;
        this.fieldBoosts = fieldBoosts;
    }

    private static Map<String, Float> createDefaultBoosts() {
        Map<String, Float> boosts = new HashMap<>();
        // The title (article headline) carries high topical density; content provides depth
        boosts.put(IndexSchema.TITLE, 1.5f);
        boosts.put(IndexSchema.CONTENT, 1.0f);
        return boosts;
    }

    /**
     * Builds the raw query string for a topic according to the given strategy.
     *
     * @param topic    The parsed TREC topic.
     * @param strategy The field combination strategy.
     * @return Sanitized query string ready for Lucene parsing.
     */
    public String buildQueryText(Topic topic, QueryStrategy strategy) {
        StringBuilder queryText = new StringBuilder();

        switch (strategy) {
            case TITLE_ONLY -> {
                queryText.append(topic.title());
            }
            case TITLE_DESC -> {
                queryText.append(topic.title()).append(" ");
                if (!topic.description().isEmpty()) {
                    queryText.append(topic.description());
                }
            }
            case TITLE_DESC_NARR -> {
                queryText.append(topic.title()).append(" ");
                if (!topic.description().isEmpty()) {
                    queryText.append(topic.description()).append(" ");
                }
                // Filter out negative guidance statements from the narrative
                String positiveNarrative = NarrativeFilter.extractPositiveInformation(topic.narrative());
                if (!positiveNarrative.isEmpty()) {
                    queryText.append(positiveNarrative);
                }
            }
        }

        return sanitizeQueryText(queryText.toString());
    }

    /**
     * Parses the formulated query string into a Lucene {@link Query} targeting multiple fields.
     *
     * @param topic    The parsed TREC topic.
     * @param strategy The field combination strategy.
     * @return Executable Lucene Query.
     * @throws ParseException If parsing syntax fails.
     */
    public Query formulateLuceneQuery(Topic topic, QueryStrategy strategy) throws ParseException {
        String queryText = buildQueryText(topic, strategy);
        if (queryText.isBlank()) {
            queryText = sanitizeQueryText(topic.title());
        }

        MultiFieldQueryParser multiParser = new MultiFieldQueryParser(targetFields, analyzer, fieldBoosts);
        multiParser.setDefaultOperator(QueryParser.Operator.OR);
        return multiParser.parse(queryText);
    }

    /**
     * Sanitizes raw text so that characters reserved by Lucene's QueryParser
     * (+ - && || ! ( ) { } [ ] ^ " ~ * ? : \ /) are cleanly escaped or stripped.
     */
    public String sanitizeQueryText(String raw) {
        if (raw == null) return "";
        // Replace punctuation characters with spaces while preserving words and alphanumeric tokens
        String cleaned = raw.replaceAll("[^a-zA-Z0-9\\s]", " ");
        // Collapse consecutive whitespace
        return cleaned.replaceAll("\\s+", " ").trim();
    }
}
