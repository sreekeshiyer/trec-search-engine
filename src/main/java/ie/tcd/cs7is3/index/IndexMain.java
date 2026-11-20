package ie.tcd.cs7is3.index;

import ie.tcd.cs7is3.retrieval.AnalyzerFactory;
import org.apache.lucene.analysis.Analyzer;

import java.nio.file.Path;

/** Command-line batch index builder for analyzer comparisons. */
public final class IndexMain {

    private IndexMain() {}

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 4) {
            System.err.println("Usage: IndexMain <corpusDir> <indexDir> [analyzer] [threads]");
            System.err.println("Analyzers: standard, english, porter, kstem, snowball, news-porter, news-kstem, news-snowball");
            System.exit(2);
        }

        String analyzerName = args.length > 2 ? args[2] : "news-porter";
        int threads = args.length > 3
                ? Integer.parseInt(args[3])
                : Runtime.getRuntime().availableProcessors();

        Analyzer analyzer = AnalyzerFactory.create(analyzerName);
        try (IndexManager index = new IndexManager(Path.of(args[1]), analyzer)) {
            long indexed = index.buildIndex(Path.of(args[0]), threads);
            System.out.printf("Indexed %,d documents with analyzer '%s' into %s%n",
                    indexed, analyzerName, Path.of(args[1]).toAbsolutePath());
        }
    }
}
