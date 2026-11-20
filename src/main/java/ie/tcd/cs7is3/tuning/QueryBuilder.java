package ie.tcd.cs7is3.tuning;

import ie.tcd.cs7is3.index.IndexSchema;
import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.topic.NarrativeFilter;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.PhraseQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.TermQuery;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns a topic into a weighted bag of analysed terms and then into a Lucene query.
 *
 * <p>Unlike passing the whole topic text through a QueryParser, each topic section gets its own weight
 * (title terms usually matter most), words that are only TREC instructions ("relevant", "documents",
 * "discuss", ...) are dropped, and optional proximity clauses reward documents where adjacent title words
 * appear close together.
 */
public final class QueryBuilder {

    /** Words used to phrase TREC topics that say nothing about the information need. */
    private static final List<String> TOPIC_STOPWORDS = List.of(
            "document", "documents", "relevant", "relevance", "irrelevant", "discuss", "discusses", "discussing",
            "discussion", "describe", "describes", "describing", "description", "identify", "identifies",
            "identifying", "information", "find", "finding", "mention", "mentions", "mentioning", "include",
            "includes", "including", "concern", "concerns", "concerning", "regarding", "pertain", "pertaining",
            "pertinent", "item", "items", "instance", "instances", "example", "examples", "specific",
            "specifically", "particular", "considered", "consider", "contain", "contains", "containing", "provide",
            "provides", "cite", "cites", "citing", "focus", "focuses", "will", "must",
            "also", "etc", "e.g", "i.e", "any", "what", "which", "who", "whom", "how", "where", "when", "why",
            "whether", "other", "others", "some", "should", "would", "could", "may", "might", "can", "do", "does",
            "did", "has", "have", "had", "been", "being", "were", "was", "about", "within", "without", "from",
            "upon", "only", "more", "most", "less", "much", "many", "very", "all", "each", "both",
            "either", "neither", "aspect", "aspects",
            "report", "reports", "reported", "reporting", "story", "stories", "article",
            "articles", "mere", "merely");

    private final Analyzer analyzer;
    private final Set<String> topicStop = new HashSet<>();

    public QueryBuilder(Analyzer analyzer) {
        this.analyzer = analyzer;
        for (String w : TOPIC_STOPWORDS) {
            topicStop.addAll(analyze(w, Integer.MAX_VALUE));   // store the stemmed form
        }
    }

    /** Analysed tokens of {@code text} in order (lower-cased, stop-worded, stemmed by the index analyzer). */
    public List<String> analyze(String text, int maxTokens) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        try (TokenStream ts = analyzer.tokenStream(IndexSchema.CONTENT, text)) {
            CharTermAttribute term = ts.addAttribute(CharTermAttribute.class);
            ts.reset();
            while (ts.incrementToken() && out.size() < maxTokens) {
                out.add(term.toString());
            }
            ts.end();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /** Query terms of a description or narrative, without TREC instruction words and one-letter tokens. */
    public List<String> queryTerms(String text) {
        List<String> out = new ArrayList<>();
        for (String t : analyze(text, Integer.MAX_VALUE)) {
            if (t.length() >= 2 && !topicStop.contains(t)) out.add(t);
        }
        return out;
    }

    /** Analysed title terms (instruction words are not removed from titles: every title word matters). */
    public List<String> titleTerms(Topic topic) {
        List<String> out = new ArrayList<>();
        for (String t : analyze(topic.title(), Integer.MAX_VALUE)) {
            if (t.length() >= 2) out.add(t);
        }
        return out;
    }

    /** Weighted bag of words for a topic: weight = sum over sections of (section weight x occurrences). */
    public Map<String, Double> weights(Topic topic, RunConfig c) {
        Map<String, Double> w = new LinkedHashMap<>();
        add(w, titleTerms(topic), c.wTitle());          // title words are always kept
        add(w, queryTerms(topic.description()), c.wDesc());
        if (c.wNarr() > 0) {
            add(w, queryTerms(NarrativeFilter.extractPositiveInformation(topic.narrative())), c.wNarr());
        }
        if (w.isEmpty()) {
            add(w, analyze(topic.title(), Integer.MAX_VALUE), 1);   // never send an empty query
        }
        return w;
    }

    private static void add(Map<String, Double> w, List<String> terms, double weight) {
        if (weight <= 0) return;
        for (String t : terms) w.merge(t, weight, Double::sum);
    }

    /**
     * Builds the Lucene query: one clause per term on {@code content} (and on {@code title} / {@code lead} when
     * their boosts are > 0),
     * plus optional proximity clauses for adjacent title terms. Weights are scaled so the largest is 1.
     */
    public Query build(Map<String, Double> weights, List<String> titleTerms, RunConfig c) {
        double max = weights.values().stream().mapToDouble(Double::doubleValue).max().orElse(1);
        BooleanQuery.Builder b = new BooleanQuery.Builder();
        for (Map.Entry<String, Double> e : weights.entrySet()) {
            float w = (float) (e.getValue() / max);
            if (w <= 0) continue;
            b.add(new BoostQuery(new TermQuery(new Term(IndexSchema.CONTENT, e.getKey())), w), BooleanClause.Occur.SHOULD);
            if (c.titleBoost() > 0) {
                b.add(new BoostQuery(new TermQuery(new Term(IndexSchema.TITLE, e.getKey())), (float) (w * c.titleBoost())),
                        BooleanClause.Occur.SHOULD);
            }
            if (c.leadBoost() > 0) {
                b.add(new BoostQuery(new TermQuery(new Term(IndexSchema.LEAD, e.getKey())), (float) (w * c.leadBoost())),
                        BooleanClause.Occur.SHOULD);
            }
        }
        if (c.phrase() > 0) {
            for (int i = 0; i + 1 < titleTerms.size(); i++) {
                String a = titleTerms.get(i);
                String z = titleTerms.get(i + 1);
                if (a.equals(z)) continue;
                b.add(new BoostQuery(new PhraseQuery(c.slop(), IndexSchema.CONTENT, a, z), (float) c.phrase()),
                        BooleanClause.Occur.SHOULD);
            }
        }
        return b.build();
    }
}
