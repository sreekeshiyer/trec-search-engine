package ie.tcd.cs7is3;

import ie.tcd.cs7is3.index.IndexManager;
import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.retrieval.AnalyzerFactory;
import ie.tcd.cs7is3.retrieval.ModelFactory;
import ie.tcd.cs7is3.retrieval.TopicQueryRunner;
import ie.tcd.cs7is3.topic.PseudoRelevanceFeedback;
import ie.tcd.cs7is3.topic.QueryStrategy;
import ie.tcd.cs7is3.topic.TopicParser;
import ie.tcd.cs7is3.topic.TopicQueryFormulator;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * End-to-end pipeline for the TREC Search Engine:
 * <ol>
 *   <li>Role 1 - {@link ie.tcd.cs7is3.ingest.CorpusReader}: parses FT, FR94, FBIS and LA Times.</li>
 *   <li>Role 2 - {@link IndexManager} / {@link ie.tcd.cs7is3.index.IndexSchema}: builds the Lucene index
 *       (fields docno, title, content) with an analyzer from {@link AnalyzerFactory}.</li>
 *   <li>Role 3 - {@link TopicParser}, {@link TopicQueryFormulator}, {@link PseudoRelevanceFeedback}:
 *       topic parsing, query formulation, narrative filtering and PRF.</li>
 *   <li>Part 4 - {@link ModelFactory} retrieval model and {@link TopicQueryRunner}: 1000 results per topic
 *       written as TREC run files for trec_eval.</li>
 * </ol>
 *
 * <p>Every missing input (corpus, topics, index) stops the run with an error; nothing falls back to
 * sample data.
 *
 * <pre>
 * java --enable-native-access=ALL-UNNAMED -jar target/trec-search-engine-1.0.0-SNAPSHOT.jar [options]
 *   --data DIR          corpus folder with ft/ fr94/ fbis/ latimes/   (default data)
 *   --topics FILE       TREC topics file                              (default topics)
 *   --index DIR         index folder                                  (default index)
 *   --results DIR       output folder for run files                   (default results)
 *   --analyzer NAME     see AnalyzerFactory                           (default news-porter)
 *   --model SPEC        bm25 | bm25:k1=0.9,b=0.4 | lmd:mu=1000 | ...  (default bm25)
 *   --strategy S        TITLE_ONLY | TITLE_DESC | TITLE_DESC_NARR     (default TITLE_DESC)
 *   --top N             results per topic                             (default 1000)
 *   --threads N         indexing threads                              (default: all cores)
 *   --search-only       reuse the existing index instead of rebuilding it
 * </pre>
 */
public class App {

    private static final long EXPECTED_DOCS = 528_155;
    private static final int EXPECTED_TOPICS = 50;

    public static void main(String[] args) {
        Map<String, String> opt;
        try {
            opt = parseArgs(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            printUsage();
            System.exit(2);
            return;
        }
        try {
            run(opt);
        } catch (Exception e) {
            System.err.println("\nPipeline failed: " + e.getMessage());
            e.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static void run(Map<String, String> opt) throws Exception {
        Path dataDir = Path.of(opt.getOrDefault("data", "data"));
        Path topicsFile = Path.of(opt.getOrDefault("topics", "topics"));
        Path indexDir = Path.of(opt.getOrDefault("index", "index"));
        Path resultsDir = Path.of(opt.getOrDefault("results", "results"));
        String analyzerName = opt.getOrDefault("analyzer", "news-porter");
        String modelSpec = opt.getOrDefault("model", "bm25");
        QueryStrategy strategy = QueryStrategy.valueOf(opt.getOrDefault("strategy", "TITLE_DESC").toUpperCase(Locale.ROOT));
        int topN = Integer.parseInt(opt.getOrDefault("top", "1000"));
        int threads = Integer.parseInt(opt.getOrDefault("threads",
                String.valueOf(Runtime.getRuntime().availableProcessors())));
        boolean searchOnly = opt.containsKey("search-only");

        System.out.println("CS7IS3 TREC Search Engine - Apache Lucene 10.6.0 (Java 25)");
        System.out.printf("  data=%s  topics=%s  index=%s  analyzer=%s  model=%s  strategy=%s  top=%d%n%n",
                dataDir, topicsFile, indexDir, analyzerName, modelSpec, strategy, topN);

        // Check every input before the long indexing step
        ModelFactory.create(modelSpec);           // fails fast on a bad model spec
        AnalyzerFactory.create(analyzerName).close();
        List<Topic> topics = loadTopics(topicsFile);

        // STEP 1-2: parse the corpus (Role 1) and build the index (Role 2)
        if (searchOnly) {
            System.out.println("[1-2] --search-only: reusing the index in " + indexDir.toAbsolutePath());
        } else {
            buildIndex(dataDir, indexDir, analyzerName, threads);
        }

        // STEP 3-4: topics, queries, PRF (Role 3) and retrieval runs (Part 4)
        IndexSearcher.setMaxClauseCount(Math.max(IndexSearcher.getMaxClauseCount(), 8192));
        try (Directory dir = FSDirectory.open(indexDir)) {
            if (!DirectoryReader.indexExists(dir)) {
                throw new IllegalStateException("No index found in " + indexDir.toAbsolutePath()
                        + (searchOnly ? " (run once without --search-only to build it)" : ""));
            }
            try (DirectoryReader reader = DirectoryReader.open(dir);
                 Analyzer analyzer = AnalyzerFactory.create(analyzerName)) {

                String builtWith = IndexManager.analyzerOf(reader);
                if (!builtWith.isEmpty() && !builtWith.equals(analyzerName)) {
                    throw new IllegalStateException("The index in " + indexDir + " was built with analyzer '"
                            + builtWith + "' but --analyzer is '" + analyzerName
                            + "'. Queries must use the same analyzer: pass --analyzer " + builtWith);
                }
                System.out.printf("%n[3] Searching %,d documents with %s%n", reader.numDocs(), modelSpec);

                IndexSearcher searcher = new IndexSearcher(reader);
                searcher.setSimilarity(ModelFactory.create(modelSpec));
                TopicQueryFormulator formulator = new TopicQueryFormulator(analyzer);
                PseudoRelevanceFeedback prf = new PseudoRelevanceFeedback(analyzer);

                showDemo(searcher, topics.get(0), formulator, prf, strategy);

                Path queriesTsv = resultsDir.resolve("queries_" + strategy + ".tsv");
                writeQueriesTsv(topics, formulator, strategy, queriesTsv);

                String tag = ModelFactory.runTag(modelSpec);
                Path baselineRun = resultsDir.resolve("run_" + tag + "_" + strategy + ".txt");
                Path prfRun = resultsDir.resolve("run_" + tag + "_" + strategy + "_prf.txt");

                System.out.println("\n[4] Running " + topics.size() + " topics (baseline and PRF)...");
                TopicQueryRunner.RunResult result = TopicQueryRunner.run(
                        searcher, topics, formulator, prf, strategy, topN, tag, baselineRun, prfRun);

                System.out.printf("  -> %,d lines written to %s%n", result.baselineLines(), baselineRun);
                System.out.printf("  -> %,d lines written to %s%n", result.prfLines(), prfRun);
                System.out.println("  Sample lines:");
                result.prfSampleLines().forEach(line -> System.out.println("    " + line));

                checkResults(result, topN);
                printNextSteps(baselineRun, prfRun, queriesTsv, indexDir, analyzerName);
            }
        }
    }

    // ------------------------------------------------------------------ steps

    private static List<Topic> loadTopics(Path topicsFile) throws IOException {
        if (!Files.isRegularFile(topicsFile)) {
            throw new IllegalStateException("Topics file not found: " + topicsFile.toAbsolutePath());
        }
        List<Topic> topics = new TopicParser().parseFile(topicsFile);
        if (topics.isEmpty()) {
            throw new IllegalStateException("No <top> topics could be parsed from " + topicsFile.toAbsolutePath());
        }
        System.out.printf("[0] Parsed %d topics (%s to %s) from %s%n",
                topics.size(), topics.get(0).id(), topics.get(topics.size() - 1).id(), topicsFile);
        if (topics.size() != EXPECTED_TOPICS) {
            System.err.printf("WARNING: expected %d topics, parsed %d%n", EXPECTED_TOPICS, topics.size());
        }
        return topics;
    }

    private static void buildIndex(Path dataDir, Path indexDir, String analyzerName, int threads) throws IOException {
        System.out.printf("[1-2] Parsing %s and indexing into %s (%d threads). This takes a while...%n",
                dataDir.toAbsolutePath(), indexDir.toAbsolutePath(), threads);
        long start = System.nanoTime();
        try (IndexManager indexManager = new IndexManager(indexDir, analyzerName)) {
            long n = indexManager.buildIndex(dataDir, threads);   // throws if data folder is missing or empty
            System.out.printf("  -> Indexed %,d documents in %.1f min%n", n, (System.nanoTime() - start) / 6e10);
            if (n != EXPECTED_DOCS) {
                System.err.printf("WARNING: expected %,d documents for the full corpus, indexed %,d.%n"
                        + "         Fine for a test subset, wrong for the submission.%n", EXPECTED_DOCS, n);
            }
        }
    }

    private static void showDemo(IndexSearcher searcher, Topic topic, TopicQueryFormulator formulator,
                                 PseudoRelevanceFeedback prf, QueryStrategy strategy) throws Exception {
        System.out.println("\n  Query formulation for topic " + topic.id() + " (" + topic.title() + "):");
        for (QueryStrategy s : QueryStrategy.values()) {
            System.out.printf("    %-16s -> %s%n", s, formulator.buildQueryText(topic, s));
        }
        Query query = formulator.formulateLuceneQuery(topic, strategy);
        PseudoRelevanceFeedback.PRFResult expanded = prf.expandQuery(searcher, query);
        System.out.print("  PRF expansion terms:");
        for (PseudoRelevanceFeedback.ExpandedTerm t : expanded.expansionTerms()) {
            System.out.printf(Locale.ROOT, " %s(%.2f)", t.term(), t.weight());
        }
        System.out.println();
    }

    /** Writes "topicId TAB query text" so Part 4's RetrievalMain can run the same queries with other models. */
    private static void writeQueriesTsv(List<Topic> topics, TopicQueryFormulator formulator,
                                        QueryStrategy strategy, Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (Topic t : topics) {
                w.write(t.id() + "\t" + formulator.buildQueryText(t, strategy));
                w.newLine();
            }
        }
        System.out.println("\n  Topic queries for Part 4 written to " + file);
    }

    private static void checkResults(TopicQueryRunner.RunResult result, int topN) {
        StringBuilder shortTopics = new StringBuilder();
        int empty = 0;
        for (Map.Entry<String, Integer> e : result.hitsPerTopic().entrySet()) {
            if (e.getValue() == 0) empty++;
            if (e.getValue() < topN) shortTopics.append(' ').append(e.getKey()).append('(').append(e.getValue()).append(')');
        }
        if (result.prfLines() == 0) {
            throw new IllegalStateException("No results for any topic: check the index and the analyzer.");
        }
        if (shortTopics.length() == 0) {
            System.out.printf("  Check: all %d topics returned %d results.%n", result.hitsPerTopic().size(), topN);
        } else {
            System.err.println("WARNING: topics with fewer than " + topN + " results:" + shortTopics);
            if (empty > 0) System.err.println("WARNING: " + empty + " topics returned nothing.");
        }
    }

    private static void printNextSteps(Path baselineRun, Path prfRun, Path queriesTsv, Path indexDir,
                                       String analyzerName) {
        System.out.println("\nNext steps:");
        System.out.println("  Evaluate:  trec_eval/trec_eval -m map -m P.5,10 -m recall.1000 <qrels> " + prfRun);
        System.out.println("             (or: python3 scripts/evaluate.py --qrels <qrels> --runs " + baselineRun.getParent() + ")");
        System.out.println("  Model grid (Part 4):");
        System.out.println("    java --enable-native-access=ALL-UNNAMED -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar \\");
        System.out.println("      ie.tcd.cs7is3.retrieval.RetrievalMain grid " + indexDir + " " + queriesTsv
                + " results/grid --analyzer " + analyzerName + " --fields title^1.5,content");
    }

    // ------------------------------------------------------------------ arguments

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opt = new HashMap<>();
        List<String> withValue = List.of("data", "topics", "index", "results", "analyzer", "model",
                "strategy", "top", "threads");
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (a.equals("--help") || a.equals("-h")) {
                printUsage();
                System.exit(0);
            } else if (a.equals("--search-only")) {
                opt.put("search-only", "true");
            } else if (a.startsWith("--") && withValue.contains(a.substring(2))) {
                if (i + 1 >= args.length) throw new IllegalArgumentException("Option " + a + " needs a value");
                opt.put(a.substring(2), args[++i]);
            } else {
                throw new IllegalArgumentException("Unknown argument: " + a);
            }
        }
        return opt;
    }

    private static void printUsage() {
        System.out.println("""
            Usage: java --enable-native-access=ALL-UNNAMED -jar target/trec-search-engine-1.0.0-SNAPSHOT.jar [options]
              --data DIR          corpus folder with ft/ fr94/ fbis/ latimes/   (default data)
              --topics FILE       TREC topics file                              (default topics)
              --index DIR         index folder                                  (default index)
              --results DIR       output folder for run files                   (default results)
              --analyzer NAME     standard|english|porter|kstem|snowball|news-porter|news-kstem|news-snowball
                                                                                (default news-porter)
              --model SPEC        bm25 | bm25:k1=0.9,b=0.4 | vsm | lmd:mu=1000 | lmjm:lambda=0.7 | dfr | ib
                                                                                (default bm25)
              --strategy S        TITLE_ONLY | TITLE_DESC | TITLE_DESC_NARR     (default TITLE_DESC)
              --top N             results per topic                             (default 1000)
              --threads N         indexing threads                              (default: all cores)
              --search-only       reuse the existing index instead of rebuilding it
            """);
    }
}
