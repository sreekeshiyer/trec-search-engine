package ie.tcd.cs7is3.retrieval;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.standard.StandardAnalyzer;

/**
 * Placeholder analyzers for the Part 4 prototype.
 *
 * Role 2 owns the real analyzer for the final system. Whatever they build,
 * the SAME analyzer must be used at indexing time and at query time,
 * so it should be plugged in here once it is ready.
 */
public final class AnalyzerFactory {

    private AnalyzerFactory() {}

    public static Analyzer create(String name) {
        switch (name) {
            case "standard":
                return new StandardAnalyzer();
            case "english":
                return new EnglishAnalyzer();
            default:
                throw new IllegalArgumentException("Unknown analyzer '" + name + "'. Use standard or english.");
        }
    }
}
