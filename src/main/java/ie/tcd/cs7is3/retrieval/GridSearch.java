package ie.tcd.cs7is3.retrieval;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

/**
 * Runs the same queries with many retrieval models and parameter values,
 * writing one run file per setting into a results folder.
 * scripts/evaluate.py then turns that folder into a league table.
 *
 * The index is opened once and shared by every run; only the
 * retrieval model (Similarity) changes between runs.
 */
public final class GridSearch {

    private GridSearch() {}

    /** The default parameter grid. Edit these lists to widen or narrow the search. */
    public static List<String> defaultGrid() {
        List<String> specs = new ArrayList<>();

        specs.add("vsm");

        for (float k1 : new float[] {0.6f, 0.9f, 1.2f, 1.5f, 1.8f}) {
            for (float b : new float[] {0.3f, 0.5f, 0.75f, 0.9f}) {
                specs.add(String.format(Locale.ROOT, "bm25:k1=%.2f,b=%.2f", k1, b));
            }
        }
        for (float mu : new float[] {100f, 300f, 500f, 1000f, 2000f}) {
            specs.add(String.format(Locale.ROOT, "lmd:mu=%.0f", mu));
        }
        for (float lambda : new float[] {0.1f, 0.3f, 0.5f, 0.7f, 0.9f}) {
            specs.add(String.format(Locale.ROOT, "lmjm:lambda=%.1f", lambda));
        }
        specs.add("dfr");
        specs.add("ib");

        return specs;
    }

    public static void run(Path indexDir, Path queriesTsv, Path resultsDir, Analyzer analyzer,
                           Map<String, Float> fields, int topN, List<String> specs) throws IOException {

        List<QueryRunner.QueryEntry> queries = QueryRunner.readQueries(queriesTsv);
        System.out.println("Loaded " + queries.size() + " queries; running " + specs.size() + " settings");

        try (Directory dir = FSDirectory.open(indexDir);
             DirectoryReader reader = DirectoryReader.open(dir)) {

            int n = 0;
            for (String spec : specs) {
                IndexSearcher searcher = new IndexSearcher(reader);
                searcher.setSimilarity(ModelFactory.create(spec));

                String tag = ModelFactory.runTag(spec);
                Path runFile = resultsDir.resolve(tag + ".txt");
                QueryRunner.run(searcher, analyzer, fields, queries, topN, tag, runFile);

                n++;
                System.out.printf(Locale.ROOT, "[%d/%d] %s -> %s%n", n, specs.size(), spec, runFile);
            }
        }
    }
}
