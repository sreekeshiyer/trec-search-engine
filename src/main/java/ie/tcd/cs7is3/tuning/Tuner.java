package ie.tcd.cs7is3.tuning;

import ie.tcd.cs7is3.index.IndexManager;
import ie.tcd.cs7is3.index.IndexSchema;
import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.retrieval.AnalyzerFactory;
import ie.tcd.cs7is3.retrieval.ModelFactory;
import ie.tcd.cs7is3.topic.TopicParser;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Finds the best retrieval configuration for the topics and qrels, then writes its run file.
 *
 * <p>Every index is opened once and every configuration is scored in Java with trec_eval's definitions, so a
 * hundred configurations take minutes. The search is a staged coordinate ascent; each stage starts from the best
 * configuration so far:
 * <ol>
 *   <li>index: which analyzer's index (only when several are given)</li>
 *   <li>model: BM25, LM Dirichlet, DFR (4 variants), IB (2), axiomatic F2-EXP / F2-LOG, DFI</li>
 *   <li>query: weights of title / description / narrative terms</li>
 *   <li>title, lead: extra weight for matches in the headline and in the lead (headline + first words)</li>
 *   <li>phrase: proximity of adjacent title words</li>
 *   <li>rm3: feedback documents, terms, interpolation weight, minimum feedback documents per term</li>
 *   <li>refine: model parameters again around the best values, with everything else switched on</li>
 *   <li>fusion: the best run of each model family / index, fused with CombSUM or reciprocal rank fusion</li>
 * </ol>
 *
 * <pre>
 * java -Xmx6g -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar ie.tcd.cs7is3.tuning.Tuner \
 *      --index porter=index-porter,kstem=index-kstem --topics topics --qrels qrels.assignment2.part1
 *      [--out results/tuning] [--threads 4] [--stages index,model,query,title,lead,phrase,rm3,refine,fusion]
 *      [--start "label"] [--config "label or fuse:..."]
 * </pre>
 */
public final class Tuner implements Closeable {

    private static final int DEPTH = 1000;
    private static final String ALL_STAGES = "index,model,query,title,lead,phrase,rm3,refine,fusion";

    /** One opened index with its analyzer. */
    private record Ctx(String name, Directory dir, DirectoryReader reader, IndexSearcher searcher, Analyzer analyzer,
                       QueryBuilder qb, Rm3 rm3, String[] docnos) {
    }

    /** Ranked DOCNOs and scores per topic. */
    private record Run(Map<String, List<String>> docs, Map<String, List<Float>> scores) {
    }

    private final Map<String, Ctx> ctxs = new LinkedHashMap<>();
    private final String defaultIndex;
    private final List<Topic> topics;
    private final List<String> topicIds = new ArrayList<>();
    private final Qrels qrels;
    private final ExecutorService pool;
    private final Map<String, Metrics> cache = new HashMap<>();
    /** "index|family" -> best model spec of that family, from the model stage (for fusion). */
    private final Map<String, Map.Entry<String, Double>> bestPerFamily = new LinkedHashMap<>();
    private final Path out;
    private final Path allRunsFile;

    private Tuner(Map<String, Path> indexes, String analyzerOverride, List<Topic> topics, Qrels qrels, int threads,
                  Path out, boolean logRuns) throws IOException {
        this.topics = topics;
        for (Topic t : topics) topicIds.add(t.id());
        this.qrels = qrels;
        this.pool = Executors.newFixedThreadPool(threads);
        this.out = out;
        Files.createDirectories(out);
        this.allRunsFile = logRuns ? out.resolve("all_runs.tsv") : null;
        if (allRunsFile != null) {
            Files.writeString(allRunsFile, "MAP\tP5\tP10\tR1000\tconfig\n", StandardCharsets.UTF_8);
        }

        for (Map.Entry<String, Path> e : indexes.entrySet()) {
            long t0 = System.nanoTime();
            Directory dir = FSDirectory.open(e.getValue());
            DirectoryReader reader = DirectoryReader.open(dir);
            String analyzerName = analyzerOverride != null ? analyzerOverride : IndexManager.analyzerOf(reader);
            if (analyzerName.isEmpty()) analyzerName = "news-porter";
            Analyzer analyzer = AnalyzerFactory.create(analyzerName);
            QueryBuilder qb = new QueryBuilder(analyzer);

            // docID -> DOCNO, read once, so ranking 1000 documents per topic does not decompress whole documents
            String[] docnos = new String[reader.maxDoc()];
            StoredFields stored = reader.storedFields();
            Set<String> docnoOnly = Set.of(IndexSchema.DOCNO);
            for (int i = 0; i < docnos.length; i++) {
                docnos[i] = stored.document(i, docnoOnly).get(IndexSchema.DOCNO);
            }
            ctxs.put(e.getKey(), new Ctx(e.getKey(), dir, reader, new IndexSearcher(reader), analyzer, qb,
                    new Rm3(qb), docnos));
            System.out.printf("Index %s (%s): %,d documents, analyzer %s, loaded in %.0f s%n", e.getKey(),
                    e.getValue(), reader.numDocs(), analyzerName, (System.nanoTime() - t0) / 1e9);
        }
        this.defaultIndex = ctxs.keySet().iterator().next();
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opt = parseArgs(args);
        Map<String, Path> indexes = parseIndexes(opt.getOrDefault("index", "index"));
        Path topicsFile = Path.of(opt.getOrDefault("topics", "topics"));
        Path qrelsFile = Path.of(require(opt, "qrels"));
        Path outDir = Path.of(opt.getOrDefault("out", "results/tuning"));
        int threads = Integer.parseInt(opt.getOrDefault("threads", String.valueOf(Runtime.getRuntime().availableProcessors())));
        List<String> stages = List.of(opt.getOrDefault("stages", ALL_STAGES).split(","));

        IndexSearcher.setMaxClauseCount(65_536);
        List<Topic> topics = new TopicParser().parseFile(topicsFile);
        Qrels qrels = Qrels.load(qrelsFile);
        System.out.printf("%d topics; qrels: %d topics with %,d relevant documents%n",
                topics.size(), qrels.topicCount(), qrels.totalRelevant());

        try (Tuner tuner = new Tuner(indexes, opt.get("analyzer"), topics, qrels, threads, outDir, true)) {
            if (opt.containsKey("config")) {
                tuner.runFixed(opt.get("config"));
            } else {
                RunConfig start = opt.containsKey("start") ? RunConfig.parse(opt.get("start")) : RunConfig.defaults();
                tuner.tune(start, stages);
            }
        }
    }

    // ------------------------------------------------------------------ search over configurations

    private void tune(RunConfig start, List<String> stages) throws Exception {
        if (start.index().isEmpty()) start = start.withIndex(defaultIndex);
        System.out.printf("%nStart:  %s  %s%n", evaluate(start).row(), start.label());
        RunConfig best = start;
        String fusionLabel = null;
        Run fusionRun = null;
        double fusionMap = -1;

        for (String rawStage : stages) {
            String stage = rawStage.trim();
            List<RunConfig> candidates = new ArrayList<>();
            switch (stage) {
                case "index" -> {
                    if (ctxs.size() < 2) continue;
                    for (String name : ctxs.keySet()) candidates.add(best.withIndex(name));
                }
                case "model" -> {
                    for (double k1 : new double[]{0.6, 0.9, 1.2, 1.5}) {
                        for (double b : new double[]{0.3, 0.4, 0.5, 0.6, 0.75}) candidates.add(best.withModel(bm25(k1, b)));
                    }
                    for (int mu : new int[]{500, 1000, 1500, 2500}) candidates.add(best.withModel("lmd:mu=" + mu));
                    for (String f : new String[]{"dfr", "dfr-gb", "dfr-ineb", "dfr-ifb", "ib", "ib-spl"}) {
                        for (double c : new double[]{1, 3, 7}) candidates.add(best.withModel(f + ":c=" + num(c)));
                    }
                    candidates.add(best.withModel("axf2exp"));
                    candidates.add(best.withModel("axf2log"));
                    candidates.add(best.withModel("dfi"));
                }
                case "query" -> {
                    for (double t : new double[]{1, 2, 3}) {
                        for (double d : new double[]{0, 0.5, 1}) {
                            for (double n : new double[]{0, 0.25, 0.5}) candidates.add(best.withQuery(t, d, n));
                        }
                    }
                }
                case "title" -> {
                    for (double tb : new double[]{0, 0.1, 0.25, 0.5, 1.0}) candidates.add(best.withTitleBoost(tb));
                }
                case "lead" -> {
                    for (double lb : new double[]{0, 0.1, 0.25, 0.5, 1.0}) candidates.add(best.withLeadBoost(lb));
                }
                case "phrase" -> {
                    candidates.add(best.withPhrase(0, best.slop()));
                    for (int slop : new int[]{2, 8}) {
                        for (double ph : new double[]{0.05, 0.1, 0.2, 0.4}) candidates.add(best.withPhrase(ph, slop));
                    }
                }
                case "rm3" -> {
                    candidates.add(best.withRm3(0, best.fbTerms(), best.origWeight(), best.minDocs()));
                    for (int docs : new int[]{5, 10, 20}) {
                        for (int terms : new int[]{10, 20, 40}) {
                            for (double w : new double[]{0.3, 0.5, 0.7}) candidates.add(best.withRm3(docs, terms, w, 1));
                        }
                    }
                    best = runStage("rm3", candidates, best);
                    if (best.fbDocs() <= 0) continue;
                    candidates = new ArrayList<>();
                    for (int min : new int[]{1, 2, 3}) {
                        candidates.add(best.withRm3(best.fbDocs(), best.fbTerms(), best.origWeight(), min));
                    }
                    stage = "rm3-min";
                }
                case "refine" -> candidates.addAll(refineCandidates(best));
                case "fusion" -> {
                    Object[] f = fusionStage(best);
                    if (f != null) {
                        fusionLabel = (String) f[0];
                        fusionRun = (Run) f[1];
                        fusionMap = (Double) f[2];
                    }
                    continue;
                }
                default -> throw new IllegalArgumentException("Unknown stage '" + stage + "'. Stages: " + ALL_STAGES);
            }
            best = runStage(stage, candidates, best);
        }

        Metrics bestSingle = evaluate(best);
        if (fusionRun != null && fusionMap > bestSingle.map()) {
            System.out.printf("%nFusion beats the best single run (%.4f > %.4f).%n", fusionMap, bestSingle.map());
            finish(fusionLabel, fusionRun, start);
        } else {
            finish(best.label(), runConfig(best), start);
        }
    }

    private RunConfig runStage(String stage, List<RunConfig> candidates, RunConfig current) throws Exception {
        long t0 = System.nanoTime();
        List<Map.Entry<RunConfig, Metrics>> scored = new ArrayList<>();
        for (RunConfig c : candidates) scored.add(Map.entry(c, evaluate(c)));
        scored.add(Map.entry(current, evaluate(current)));
        scored.sort(Comparator.comparingDouble((Map.Entry<RunConfig, Metrics> e) -> e.getValue().map()).reversed());

        if (stage.equals("model")) {
            for (Map.Entry<RunConfig, Metrics> e : scored) {   // best spec of every family, for fusion
                bestPerFamily.putIfAbsent(e.getKey().index() + "|" + e.getKey().family(),
                        Map.entry(e.getKey().model(), e.getValue().map()));
            }
        }

        System.out.printf("%n=== Stage %s (%d configs, %.0f s)%n", stage, candidates.size(), (System.nanoTime() - t0) / 1e9);
        System.out.println("MAP     P@5     P@10    R@1000  config");
        for (int i = 0; i < Math.min(8, scored.size()); i++) {
            System.out.println(scored.get(i).getValue().row() + "  " + scored.get(i).getKey().label());
        }
        return scored.get(0).getKey();
    }

    private List<RunConfig> refineCandidates(RunConfig best) {
        List<RunConfig> out = new ArrayList<>();
        String family = best.family();
        Map<String, Double> p = params(best.model());
        if (family.equals("bm25")) {
            double k1 = p.getOrDefault("k1", 1.2), b = p.getOrDefault("b", 0.75);
            for (double dk : new double[]{-0.2, -0.1, 0, 0.1, 0.2}) {
                for (double db : new double[]{-0.1, -0.05, 0, 0.05, 0.1}) {
                    if (k1 + dk > 0 && b + db > 0 && b + db <= 1) out.add(best.withModel(bm25(k1 + dk, b + db)));
                }
            }
        } else if (family.equals("lmd")) {
            double mu = p.getOrDefault("mu", 2000.0);
            for (double f : new double[]{0.5, 0.75, 1, 1.25, 1.5, 2}) out.add(best.withModel("lmd:mu=" + Math.round(mu * f)));
        } else if (family.startsWith("dfr") || family.startsWith("ib")) {
            double c = p.getOrDefault("c", 1.0);
            for (double f : new double[]{0.5, 0.75, 1, 1.5, 2}) out.add(best.withModel(family + ":c=" + num(c * f)));
        } else if (family.equals("axf2exp") || family.equals("axf2log")) {
            for (double s : new double[]{0.2, 0.35, 0.5, 0.65, 0.8}) out.add(best.withModel(family + ":s=" + num(s)));
        }
        return out;
    }

    /** Fuses the best run of each model family (and index); returns {label, run, MAP} of the best fusion. */
    private Object[] fusionStage(RunConfig best) throws Exception {
        long t0 = System.nanoTime();
        // members: the tuned configuration with each family's best model, top 5 families by model-stage MAP
        List<Map.Entry<String, Map.Entry<String, Double>>> families = new ArrayList<>(bestPerFamily.entrySet());
        families.sort((a, b) -> Double.compare(b.getValue().getValue(), a.getValue().getValue()));
        List<RunConfig> members = new ArrayList<>();
        members.add(best);
        for (Map.Entry<String, Map.Entry<String, Double>> f : families) {
            if (members.size() >= 5) break;
            String index = f.getKey().substring(0, f.getKey().indexOf('|'));
            RunConfig c = best.withIndex(index).withModel(f.getValue().getKey());
            if (members.stream().noneMatch(m -> m.label().equals(c.label())
                    || (m.index().equals(c.index()) && m.family().equals(c.family())))) {
                members.add(c);
            }
        }
        if (members.size() < 2) {
            System.out.println("\n=== Stage fusion: needs the model stage first; skipped");
            return null;
        }
        List<Run> runs = new ArrayList<>();
        for (RunConfig m : members) runs.add(runConfig(m));

        List<Object[]> results = new ArrayList<>();   // {label, run, metrics}
        int n = members.size();
        for (int mask = 1; mask < (1 << n); mask++) {
            if (Integer.bitCount(mask) < 2) continue;
            List<Run> subset = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if ((mask & (1 << i)) != 0) {
                    subset.add(runs.get(i));
                    labels.add(members.get(i).label());
                }
            }
            for (String method : new String[]{"combsum", "rrf"}) {
                Run fused = fuse(subset, method);
                Metrics m = Metrics.of(fused.docs(), qrels, topicIds);
                String label = "fuse:" + method + " = " + String.join(" + ", labels);
                results.add(new Object[]{label, fused, m});
                log(m, label);
            }
        }
        results.sort((a, b) -> Double.compare(((Metrics) b[2]).map(), ((Metrics) a[2]).map()));

        System.out.printf("%n=== Stage fusion (%d members, %d fusions, %.0f s)%n", n, results.size(), (System.nanoTime() - t0) / 1e9);
        System.out.println("Members:");
        for (int i = 0; i < n; i++) System.out.println("  " + evaluate(members.get(i)).row() + "  " + members.get(i).label());
        System.out.println("MAP     P@5     P@10    R@1000  fusion");
        for (int i = 0; i < Math.min(8, results.size()); i++) {
            System.out.println(((Metrics) results.get(i)[2]).row() + "  " + results.get(i)[0]);
        }
        Object[] top = results.get(0);
        return new Object[]{top[0], top[1], ((Metrics) top[2]).map()};
    }

    // ------------------------------------------------------------------ running and scoring

    private Metrics evaluate(RunConfig c) throws Exception {
        if (c.index().isEmpty()) c = c.withIndex(defaultIndex);
        String key = c.label();
        Metrics cached = cache.get(key);
        if (cached != null) return cached;
        Metrics m = Metrics.of(runConfig(c).docs(), qrels, topicIds);
        cache.put(key, m);
        log(m, key);
        return m;
    }

    /** Ranks every topic in parallel. */
    private Run runConfig(RunConfig c) throws Exception {
        Ctx ctx = ctxs.get(c.index().isEmpty() ? defaultIndex : c.index());
        if (ctx == null) throw new IllegalArgumentException("Unknown index '" + c.index() + "'. Loaded: " + ctxs.keySet());
        ctx.searcher().setSimilarity(ModelFactory.create(c.model()));
        Map<String, Future<ScoreDoc[]>> futures = new LinkedHashMap<>();
        for (Topic t : topics) futures.put(t.id(), pool.submit(() -> rank(ctx, t, c)));

        Map<String, List<String>> docs = new HashMap<>();
        Map<String, List<Float>> scores = new HashMap<>();
        for (Map.Entry<String, Future<ScoreDoc[]>> e : futures.entrySet()) {
            ScoreDoc[] hits = e.getValue().get();
            List<String> ids = new ArrayList<>(hits.length);
            List<Float> sc = new ArrayList<>(hits.length);
            for (ScoreDoc h : hits) {
                ids.add(ctx.docnos()[h.doc]);
                sc.add(h.score);
            }
            docs.put(e.getKey(), ids);
            scores.put(e.getKey(), sc);
        }
        return new Run(docs, scores);
    }

    private static ScoreDoc[] rank(Ctx ctx, Topic topic, RunConfig c) throws IOException {
        Map<String, Double> weights = ctx.qb().weights(topic, c);
        List<String> titleTerms = ctx.qb().titleTerms(topic);
        Query query = ctx.qb().build(weights, titleTerms, c);
        if (c.fbDocs() > 0) {
            Map<String, Double> expanded = ctx.rm3().expand(ctx.searcher(), query, weights, c);
            query = ctx.qb().build(expanded, titleTerms, c);
        }
        return ctx.searcher().search(query, DEPTH).scoreDocs;
    }

    /** CombSUM of per-topic min-max normalised scores, or reciprocal rank fusion (k = 60). */
    private Run fuse(List<Run> runs, String method) {
        Map<String, List<String>> docs = new HashMap<>();
        Map<String, List<Float>> scores = new HashMap<>();
        for (String topic : topicIds) {
            Map<String, Double> acc = new HashMap<>();
            for (Run r : runs) {
                List<String> ids = r.docs().getOrDefault(topic, List.of());
                List<Float> sc = r.scores().getOrDefault(topic, List.of());
                if (ids.isEmpty()) continue;
                double max = sc.get(0), min = sc.get(sc.size() - 1);
                for (int i = 0; i < ids.size(); i++) {
                    double v = method.equals("rrf")
                            ? 1.0 / (60 + i + 1)
                            : (max > min ? (sc.get(i) - min) / (max - min) : 1.0);
                    acc.merge(ids.get(i), v, Double::sum);
                }
            }
            List<Map.Entry<String, Double>> ranked = new ArrayList<>(acc.entrySet());
            ranked.sort((a, b) -> {
                int cmp = Double.compare(b.getValue(), a.getValue());
                return cmp != 0 ? cmp : b.getKey().compareTo(a.getKey());
            });
            List<String> ids = new ArrayList<>();
            List<Float> sc = new ArrayList<>();
            for (int i = 0; i < Math.min(DEPTH, ranked.size()); i++) {
                ids.add(ranked.get(i).getKey());
                sc.add(ranked.get(i).getValue().floatValue());
            }
            docs.put(topic, ids);
            scores.put(topic, sc);
        }
        return new Run(docs, scores);
    }

    /**
     * Searches all topics with one configuration, or a fusion "fuse:method = label + label ...", and writes a TREC
     * run file. This is what {@link ie.tcd.cs7is3.App} uses for the final run. {@code qrels} may be null.
     *
     * @return the scores against the qrels, or null when no qrels are given
     */
    public static Metrics writeRun(Map<String, Path> indexes, List<Topic> topics, Qrels qrels, String config,
                                   Path runFile, String runTag, int threads) throws Exception {
        IndexSearcher.setMaxClauseCount(Math.max(IndexSearcher.getMaxClauseCount(), 65_536));
        Path dir = runFile.toAbsolutePath().getParent();
        try (Tuner t = new Tuner(indexes, null, topics, qrels, threads, dir, false)) {
            Run run = t.buildRun(config);
            writeRunFile(run, t.topicIds, runFile, runTag);
            return qrels == null ? null : Metrics.of(run.docs(), qrels, t.topicIds);
        }
    }

    private Run buildRun(String config) throws Exception {
        if (config.startsWith("fuse:")) {
            int eq = config.indexOf('=');
            String method = config.substring(5, eq).trim();
            List<Run> runs = new ArrayList<>();
            for (String label : config.substring(eq + 1).split(" \\+ ")) {
                runs.add(runConfig(RunConfig.parse(label.trim())));
            }
            return fuse(runs, method);
        }
        return runConfig(RunConfig.parse(config));
    }

    /** {@code --config}: one configuration, or a fusion "fuse:method = label + label ...". */
    private void runFixed(String config) throws Exception {
        finish(config.trim(), buildRun(config.trim()), null);
    }

    private void log(Metrics m, String label) throws IOException {
        if (allRunsFile != null) {
            Files.writeString(allRunsFile, m.row().replace("  ", "\t") + "\t" + label + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        }
    }

    private static void writeRunFile(Run run, List<String> topicIds, Path runFile, String runTag) throws IOException {
        Path parent = runFile.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        try (BufferedWriter w = Files.newBufferedWriter(runFile, StandardCharsets.UTF_8)) {
            for (String topic : topicIds) {
                List<String> ids = run.docs().getOrDefault(topic, List.of());
                List<Float> sc = run.scores().getOrDefault(topic, List.of());
                for (int i = 0; i < ids.size(); i++) {
                    w.write(String.format(Locale.ROOT, "%s Q0 %s %d %.6f %s%n", topic, ids.get(i), i + 1, sc.get(i), runTag));
                }
            }
        }
    }

    // ------------------------------------------------------------------ output

    private void finish(String label, Run run, RunConfig start) throws Exception {
        Metrics m = Metrics.of(run.docs(), qrels, topicIds);

        Path runFile = out.resolve("best_run.txt");
        writeRunFile(run, topicIds, runFile, "tuned");
        Files.writeString(out.resolve("best_config.txt"), label + "\n", StandardCharsets.UTF_8);

        Metrics base = start == null ? null : evaluate(start);
        try (BufferedWriter w = Files.newBufferedWriter(out.resolve("per_topic_ap.tsv"), StandardCharsets.UTF_8)) {
            w.write(base == null ? "topic\tAP_best\n" : "topic\tAP_start\tAP_best\tdiff\n");
            for (Map.Entry<String, Double> e : m.apPerTopic().entrySet()) {
                if (base == null) {
                    w.write(String.format(Locale.ROOT, "%s\t%.4f%n", e.getKey(), e.getValue()));
                } else {
                    double b = base.apPerTopic().getOrDefault(e.getKey(), 0.0);
                    w.write(String.format(Locale.ROOT, "%s\t%.4f\t%.4f\t%+.4f%n", e.getKey(), b, e.getValue(), e.getValue() - b));
                }
            }
        }

        System.out.println("\n=== Result");
        System.out.println("MAP     P@5     P@10    R@1000");
        if (base != null) System.out.println(base.row() + "  (start)");
        System.out.println(m.row() + "  (best)");
        System.out.println("config: " + label);
        System.out.println("\nWritten to " + out + ": best_run.txt, best_config.txt, per_topic_ap.tsv, all_runs.tsv");
        System.out.println("Check with: trec_eval/trec_eval -m map -m P.5,10 -m recall.1000 <qrels> " + runFile);
    }

    @Override
    public void close() throws IOException {
        pool.shutdownNow();
        IOException failure = null;
        for (Ctx c : ctxs.values()) {
            try {
                c.analyzer().close();
                c.reader().close();
                c.dir().close();
            } catch (IOException e) {
                if (failure == null) failure = e;
            }
        }
        if (failure != null) throw failure;
    }

    // ------------------------------------------------------------------ helpers

    private static String bm25(double k1, double b) {
        return String.format(Locale.ROOT, "bm25:k1=%.2f,b=%.2f", k1, b);
    }

    private static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.3f", v).replaceAll("0+$", "");
    }

    private static Map<String, Double> params(String spec) {
        Map<String, Double> p = new HashMap<>();
        int colon = spec.indexOf(':');
        if (colon < 0) return p;
        for (String kv : spec.substring(colon + 1).split(",")) {
            String[] x = kv.split("=");
            if (x.length == 2) p.put(x[0].trim(), Double.parseDouble(x[1].trim()));
        }
        return p;
    }

    /** "index" or "a=path1,b=path2" or "path1,path2" (named after the folder). */
    private static Map<String, Path> parseIndexes(String spec) {
        Map<String, Path> m = new LinkedHashMap<>();
        for (String part : spec.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            int eq = p.indexOf('=');
            Path path = Path.of(eq >= 0 ? p.substring(eq + 1) : p);
            String name = eq >= 0 ? p.substring(0, eq) : path.getFileName().toString();
            m.put(name, path);
        }
        if (m.isEmpty()) throw new IllegalArgumentException("--index needs at least one index folder");
        return m;
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opt = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            if (!args[i].startsWith("--") || i + 1 >= args.length) {
                throw new IllegalArgumentException("Expected --option value pairs, got: " + args[i]);
            }
            opt.put(args[i].substring(2), args[++i]);
        }
        return opt;
    }

    private static String require(Map<String, String> opt, String key) {
        String v = opt.get(key);
        if (v == null) throw new IllegalArgumentException("Missing --" + key);
        return v;
    }
}
