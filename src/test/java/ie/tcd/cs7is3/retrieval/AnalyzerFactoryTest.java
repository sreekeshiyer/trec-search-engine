package ie.tcd.cs7is3.retrieval;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class AnalyzerFactoryTest {

    @Test
    void supportsDistinctStemmersAndNewsStopWords() throws IOException {
        List<String> porter;
        List<String> kstem;
        List<String> news;
        List<String> english;
        try (Analyzer porterAnalyzer = AnalyzerFactory.create("porter");
             Analyzer kstemAnalyzer = AnalyzerFactory.create("kstem");
             Analyzer newsAnalyzer = AnalyzerFactory.create("news-porter");
             Analyzer englishAnalyzer = AnalyzerFactory.create("english")) {
            porter = terms(porterAnalyzer, "ponies said relational");
            kstem = terms(kstemAnalyzer, "ponies said relational");
            news = terms(newsAnalyzer, "ponies said relational");
            english = terms(englishAnalyzer, "ponies said relational");
        }

        assertNotEquals(porter, kstem);
        assertEquals(porter, english);
        assertEquals(List.of("poni", "said", "relat"), porter);
        assertEquals(List.of("poni", "relat"), news);
    }

    private static List<String> terms(Analyzer analyzer, String text) throws IOException {
        List<String> terms = new ArrayList<>();
        try (TokenStream stream = analyzer.tokenStream("content", text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                terms.add(term.toString());
            }
            stream.end();
        }
        return terms;
    }
}
