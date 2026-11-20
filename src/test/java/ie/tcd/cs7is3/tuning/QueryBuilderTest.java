package ie.tcd.cs7is3.tuning;

import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.retrieval.AnalyzerFactory;
import org.apache.lucene.analysis.Analyzer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryBuilderTest {

    private static final Topic TOPIC = new Topic("401", "foreign minorities, Germany",
            "What language and cultural differences impede the integration of foreign minorities in Germany?",
            "A relevant document will focus on the causes of the lack of integration in a significant way; "
                    + "that is, the mere mention of immigration difficulties is not relevant.");

    @Test
    void sectionsAreWeightedAndInstructionWordsDropped() {
        try (Analyzer analyzer = AnalyzerFactory.create("news-porter")) {
            QueryBuilder qb = new QueryBuilder(analyzer);
            String germany = qb.analyze("Germany", 10).get(0);
            String language = qb.analyze("language", 10).get(0);
            String what = qb.analyze("what", 10).isEmpty() ? "what" : qb.analyze("what", 10).get(0);
            String immigration = qb.analyze("immigration", 10).get(0);

            Map<String, Double> w = qb.weights(TOPIC, RunConfig.defaults().withQuery(2, 1, 0));
            assertEquals(3.0, w.get(germany), 1e-9);        // title (2) + description (1)
            assertEquals(1.0, w.get(language), 1e-9);       // description only
            assertFalse(w.containsKey(what));               // TREC instruction word removed
            assertFalse(w.containsKey(immigration));        // narrative weight 0

            Map<String, Double> withNarr = qb.weights(TOPIC, RunConfig.defaults().withQuery(1, 1, 0.5));
            assertFalse(withNarr.containsKey(immigration)); // the "not relevant" sentence is filtered out
            assertTrue(withNarr.containsKey(qb.analyze("causes", 10).get(0)));
        }
    }
}
