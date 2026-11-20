package ie.tcd.cs7is3.retrieval;

import ie.tcd.cs7is3.tuning.QueryBuilder;
import org.apache.lucene.analysis.Analyzer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrecAnalyzerTest {

    @Test
    void foldsAccentsAndRemovesFunctionWords() {
        try (Analyzer analyzer = AnalyzerFactory.create("trec-porter")) {
            QueryBuilder qb = new QueryBuilder(analyzer);
            assertEquals(List.of("perez", "poni"), qb.analyze("What would Pérez do about the ponies", 100));
        }
    }
}
