package ie.tcd.cs7is3;

import ie.tcd.cs7is3.index.IndexManager;
import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.topic.TopicParser;
import ie.tcd.cs7is3.tuning.Metrics;
import ie.tcd.cs7is3.tuning.Qrels;
import ie.tcd.cs7is3.tuning.Tuner;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * End-to-end pipeline for the TREC Search Engine, using the best configuration found by
 * {@link ie.tcd.cs7is3.tuning.Tuner} (MAP 0.3963 on qrels.assignment2.part1):
 * <ol>
 *   <li>Parse FT, FR94, FBIS and LA Times ({@link ie.tcd.cs7is3.ingest.CorpusReader}).</li>
 *   <li>Index with the {@code trec-kstem} analyzer: standard tokenizer, possessives, ASCII folding,
 *       lower case, extended stop list, KStem ({@link IndexManager}, {@link ie.tcd.cs7is3.index.IndexSchema}).</li>
 *   <li>For every topic: weighted query (title 1, description 1, positive narrative 0.5, TREC instruction words
 *       removed), headline boost 0.1, proximity clauses for adjacent title words (weight 0.2, window 8),
 *       RM3 feedback (5 documents, 40 terms, original weight 0.5, term in at least 2 feedback documents).</li>
 *   <li>Three runs with different retrieval models (DFR I(F)-B-H2 c=1.5, DFR I(ne)-B-H2 c=1, axiomatic F2-EXP),
 *       fused with CombSUM of min-max normalised scores, 1000 results per topic.</li>
 * </ol>
 *
 * <pre>
 * java --enable-native-access=ALL-UNNAMED -Xmx6g -jar target/trec-search-engine-1.0.0-SNAPSHOT.jar [options]
 *   --data DIR       corpus folder with ft/ fr94/ fbis/ latimes/   (default data)
 *   --topics FILE    TREC topics file                              (default topics)
 *   --index DIR      index folder                                  (default index-kstem)
 *   --run FILE       output run file                               (default results/run_final.txt)
 *   --qrels FILE     optional: print MAP, P@5, P@10, recall@1000 against these qrels
 *   --config TEXT    optional: another configuration from the tuner (default: the best one)
 *   --threads N      threads for indexing and searching            (default: all cores)
 *   --search-only    reuse the existing index instead of rebuilding it
 * </pre>
 */
public class App {

    /** Analyzer of the best configuration; the index must be built with it. */
    public static final String ANALYZER = "trec-kstem";

    /** Name under which the index is referred to in {@link #BEST_CONFIG}. */
    private static final String INDEX_NAME = "kstem";

    private static final String QUERY_AND_FEEDBACK =
            "|q:t=1,d=1,n=0.5,tb=0.1,lb=0,ph=0.2,slop=8|rm3:docs=5,terms=40,w=0.5,min=2";

    /** The best configuration found by the tuner: CombSUM fusion of three retrieval models. */
    public static final String BEST_CONFIG = "fuse:combsum = "
            + INDEX_NAME + "@dfr-ifb:c=1.5" + QUERY_AND_FEEDBACK + " + "
            + INDEX_NAME + "@dfr-ineb:c=1" + QUERY_AND_FEEDBACK + " + "
            + INDEX_NAME + "@axf2exp" + QUERY_AND_FEEDBACK;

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
        Path indexDir = Path.of(opt.getOrDefault("index", "index-kstem"));
        Path runFile = Path.of(opt.getOrDefault("run", "results/run_final.txt"));
        String config = opt.getOrDefault("config", BEST_CONFIG);
        int threads = Integer.parseInt(opt.getOrDefault("threads",
                String.valueOf(Runtime.getRuntime().availableProcessors())));
        boolean searchOnly = opt.containsKey("search-only");

        System.out.println("CS7IS3 TREC Search Engine - Apache Lucene 10.6.0 (Java 25)");
        System.out.printf("  data=%s  topics=%s  index=%s  analyzer=%s%n", dataDir, topicsFile, indexDir, ANALYZER);
        System.out.println("  config: " + config);
        System.out.println();

        // Check the cheap inputs before the long indexing step
        List<Topic> topics = loadTopics(topicsFile);
        Qrels qrels = opt.containsKey("qrels") ? Qrels.load(Path.of(opt.get("qrels"))) : null;

        if (searchOnly) {
            checkExistingIndex(indexDir);
        } else {
            buildIndex(dataDir, indexDir, threads);
        }

        System.out.printf("%n[3] Searching %d topics and writing %s ...%n", topics.size(), runFile);
        long start = System.nanoTime();
        Metrics m = Tuner.writeRun(Map.of(INDEX_NAME, indexDir), topics, qrels, config, runFile,
                "cs7is3_kstem_dfr_rm3_fusion", threads);
        System.out.printf("  -> done in %.0f s%n", (System.nanoTime() - start) / 1e9);

        checkRunFile(runFile, topics.size());
        if (m != null) {
            System.out.println("\n  MAP     P@5     P@10    R@1000   (topics judged in the qrels)");
            System.out.println("  " + m.row());
        }
        System.out.println("\nEvaluate: trec_eval/trec_eval -m map -m P.5,10 -m recall.1000 <qrels> " + runFile);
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
        System.out.printf("[0] Parsed %d topics (%s to %s)%n",
                topics.size(), topics.get(0).id(), topics.get(topics.size() - 1).id());
        if (topics.size() != EXPECTED_TOPICS) {
            System.err.printf("WARNING: expected %d topics, parsed %d%n", EXPECTED_TOPICS, topics.size());
        }
        return topics;
    }

    private static void buildIndex(Path dataDir, Path indexDir, int threads) throws IOException {
        System.out.printf("[1-2] Parsing %s and indexing into %s with %s (%d threads), ~7 min...%n",
                dataDir.toAbsolutePath(), indexDir.toAbsolutePath(), ANALYZER, threads);
        long start = System.nanoTime();
        try (IndexManager indexManager = new IndexManager(indexDir, ANALYZER)) {
            long n = indexManager.buildIndex(dataDir, threads);   // throws if the data folder is missing or empty
            System.out.printf("  -> Indexed %,d documents in %.1f min%n", n, (System.nanoTime() - start) / 6e10);
            if (n != EXPECTED_DOCS) {
                System.err.printf("WARNING: expected %,d documents for the full corpus, indexed %,d%n", EXPECTED_DOCS, n);
            }
        }
    }

    private static void checkExistingIndex(Path indexDir) throws IOException {
        try (Directory dir = FSDirectory.open(indexDir)) {
            if (!DirectoryReader.indexExists(dir)) {
                throw new IllegalStateException("No index in " + indexDir.toAbsolutePath()
                        + " (run once without --search-only to build it)");
            }
            try (DirectoryReader reader = DirectoryReader.open(dir)) {
                String builtWith = IndexManager.analyzerOf(reader);
                if (!builtWith.isEmpty() && !builtWith.equals(ANALYZER)) {
                    throw new IllegalStateException("The index in " + indexDir + " was built with '" + builtWith
                            + "', but the best configuration needs '" + ANALYZER + "'. Rebuild it without --search-only.");
                }
                System.out.printf("[1-2] --search-only: reusing %s (%,d documents, analyzer %s)%n",
                        indexDir, reader.numDocs(), builtWith.isEmpty() ? "unknown" : builtWith);
            }
        }
    }

    /** Every topic must have results; fewer than 1000 is reported. */
    private static void checkRunFile(Path runFile, int topicCount) throws IOException {
        Map<String, Integer> perTopic = new HashMap<>();
        for (String line : Files.readAllLines(runFile)) {
            String[] p = line.split(" ");
            if (p.length == 6) perTopic.merge(p[0], 1, Integer::sum);
        }
        long full = perTopic.values().stream().filter(n -> n == 1000).count();
        System.out.printf(Locale.ROOT, "  Check: %d of %d topics have results, %d have 1000.%n",
                perTopic.size(), topicCount, full);
        if (perTopic.size() < topicCount) {
            throw new IllegalStateException("Some topics have no results in " + runFile);
        }
    }

    // ------------------------------------------------------------------ arguments

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opt = new HashMap<>();
        List<String> withValue = List.of("data", "topics", "index", "run", "qrels", "config", "threads");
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
            Usage: java --enable-native-access=ALL-UNNAMED -Xmx6g -jar target/trec-search-engine-1.0.0-SNAPSHOT.jar [options]
              --data DIR       corpus folder with ft/ fr94/ fbis/ latimes/   (default data)
              --topics FILE    TREC topics file                              (default topics)
              --index DIR      index folder                                  (default index-kstem)
              --run FILE       output run file                               (default results/run_final.txt)
              --qrels FILE     optional: print MAP, P@5, P@10, recall@1000
              --config TEXT    optional: another configuration from the tuner (default: the best one)
              --threads N      threads for indexing and searching            (default: all cores)
              --search-only    reuse the existing index instead of rebuilding it
            """);
    }
}
