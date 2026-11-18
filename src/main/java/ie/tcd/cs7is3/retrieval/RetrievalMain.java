package ie.tcd.cs7is3.retrieval;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

/**
 * Part 4 (Retrieval Models, Scoring & trec_eval) command-line entry point.
 * Separate from App.java so each role can work without editing the same file.
 *
 * Run from the repo root after "mvn clean package":
 *   java --enable-native-access=ALL-UNNAMED -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar \
 *        ie.tcd.cs7is3.retrieval.RetrievalMain <command> ...
 *
 *   prepare-sample <cranfieldDir> <outDir>                  build a Cranfield test index, queries.tsv, qrels.txt
 *   search <indexDir> <queries.tsv> <model> <runFile>       one run with one retrieval model
 *   grid   <indexDir> <queries.tsv> <resultsDir>            many models / parameters, one run file each
 *
 * Options (any command):
 *   --analyzer english|standard   default english (must match the analyzer used to build the index)
 *   --fields title^2,content      fields to search and their boosts, default "content"
 *   --top 1000                    results per query, default 1000 (Part 2 requirement)
 */
public final class RetrievalMain {

    private RetrievalMain() {}

    public static void main(String[] args) throws Exception {
        List<String> pos = new ArrayList<>();
        Map<String, String> opt = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--")) {
                if (i + 1 >= args.length) {
                    fail("Option " + args[i] + " needs a value");
                }
                opt.put(args[i].substring(2), args[++i]);
            } else {
                pos.add(args[i]);
            }
        }
        if (pos.isEmpty()) {
            usage();
            return;
        }

        Analyzer analyzer = null;
        Map<String, Float> fields = null;
        int topN = 0;
        try {
            analyzer = AnalyzerFactory.create(opt.getOrDefault("analyzer", "english"));
            fields = QueryRunner.parseFields(opt.getOrDefault("fields", "content"));
            topN = Integer.parseInt(opt.getOrDefault("top", "1000"));
        } catch (IllegalArgumentException e) {
            fail(e.getMessage());
        }

        // Long queries (e.g. topic description + narrative) searched over several fields can exceed
        // Lucene's default limit of 1024 query clauses.
        IndexSearcher.setMaxClauseCount(Math.max(IndexSearcher.getMaxClauseCount(), 8192));

        try {
            dispatch(pos, analyzer, fields, topN);
        } catch (IllegalArgumentException e) {
            fail(e.getMessage());
        }
    }

    private static void dispatch(List<String> pos, Analyzer analyzer, Map<String, Float> fields, int topN)
            throws Exception {
        switch (pos.get(0)) {
            case "prepare-sample" -> {
                need(pos, 3);
                CranfieldSample.prepare(Path.of(pos.get(1)), Path.of(pos.get(2)), analyzer);
            }
            case "search" -> {
                need(pos, 5);
                String spec = pos.get(3);
                try (Directory dir = FSDirectory.open(Path.of(pos.get(1)));
                     DirectoryReader reader = DirectoryReader.open(dir)) {
                    IndexSearcher searcher = new IndexSearcher(reader);
                    searcher.setSimilarity(ModelFactory.create(spec));
                    List<QueryRunner.QueryEntry> queries = QueryRunner.readQueries(Path.of(pos.get(2)));
                    int answered = QueryRunner.run(searcher, analyzer, fields, queries, topN,
                            ModelFactory.runTag(spec), Path.of(pos.get(4)));
                    System.out.println("Searched " + queries.size() + " queries (" + answered
                            + " with results) using " + spec + " -> " + pos.get(4));
                }
            }
            case "grid" -> {
                need(pos, 4);
                GridSearch.run(Path.of(pos.get(1)), Path.of(pos.get(2)), Path.of(pos.get(3)),
                        analyzer, fields, topN, GridSearch.defaultGrid());
            }
            default -> {
                usage();
                fail("Unknown command: " + pos.get(0));
            }
        }
    }

    private static void need(List<String> pos, int count) {
        if (pos.size() != count) {
            usage();
            fail("Wrong number of arguments for " + pos.get(0));
        }
    }

    private static void fail(String message) {
        System.err.println("Error: " + message);
        System.exit(1);
    }

    private static void usage() {
        System.out.println("""
            Usage: java -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar ie.tcd.cs7is3.retrieval.RetrievalMain <command> [args] [options]

            Commands:
              prepare-sample <cranfieldDir> <outDir>
              search <indexDir> <queries.tsv> <model> <runFile>
              grid   <indexDir> <queries.tsv> <resultsDir>

            Models: bm25 | bm25:k1=0.9,b=0.4 | vsm | lmd:mu=1000 | lmjm:lambda=0.7 | dfr:c=1.0 | ib:c=1.0

            Options:
              --analyzer english|standard   (default english)
              --fields   title^2,content    (default content)
              --top      1000               (default 1000)
            """);
    }
}
