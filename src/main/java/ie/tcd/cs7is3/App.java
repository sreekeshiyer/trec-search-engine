package ie.tcd.cs7is3;

import ie.tcd.cs7is3.index.IndexManager;
import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.retrieval.TopicQueryRunner;
import ie.tcd.cs7is3.topic.PseudoRelevanceFeedback;
import ie.tcd.cs7is3.topic.QueryStrategy;
import ie.tcd.cs7is3.topic.TopicParser;
import ie.tcd.cs7is3.topic.TopicQueryFormulator;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * End-to-end integration driver for the TREC Search Engine.
 *
 * <p>Integrates:
 * <ul>
 *   <li>{@link ie.tcd.cs7is3.ingest.CorpusReader} - Source-aware ingestion for ft, fr94, fbis, and latimes.</li>
 *   <li>{@link IndexManager} - Lucene index building with exact DOCNO StringField preservation.</li>
 *   <li>
 *       {@link TopicParser}, {@link TopicQueryFormulator}, and {@link PseudoRelevanceFeedback} -
 *       Topic parsing, 3 query formulation strategies, narrative negative filtering, and PRF expansion.
 *   </li>
 *   <li>{@link TopicQueryRunner} - BM25 search and 6-column TREC run file export for trec_eval.</li>
 * </ul>
 */
public class App {

    public static void main(String[] args) {
        System.out.println("================================================================================");
        System.out.println("   CS7IS3 Information Retrieval - Apache Lucene 10.6.0 (Java 25)               ");
        System.out.println("   End-to-End Pipeline: Production Corpus & Topics Integration                 ");
        System.out.println("================================================================================\n");

        try {
            // -------------------------------------------------------------------------
            // STEP 1: Task 1 - Ingest & Parse Corpus Documents (ft, fr94, fbis, latimes)
            // -------------------------------------------------------------------------
            System.out.println("[TASK 1: Corpus Ingestion] Initializing corpus reader...");

            // Path to your raw search collection directory
            Path corpusDir = args.length > 0 ? Paths.get(args[0]) : Paths.get("data");

            // -------------------------------------------------------------------------
            // STEP 2: Task 2 - Build Lucene Index with Standard Schema
            // -------------------------------------------------------------------------
            System.out.println("\n[TASK 2: Indexing Architecture] Building Lucene index schema...");
            try (IndexManager indexManager = new IndexManager(Paths.get("index"))) {
                // Stream documents directly from the corpus directory into IndexWriter
                long indexedDocs = indexManager.buildIndexFromCorpus(corpusDir);
                System.out.printf("  -> Lucene index built successfully with %,d documents.%n", indexedDocs);
                IndexSearcher searcher = indexManager.getIndexSearcher();

                // ---------------------------------------------------------------------
                // STEP 3: Task 3 - Topic Parsing, Query Formulation & PRF Expansion
                // ---------------------------------------------------------------------
                System.out.println("\n[TASK 3: Topic Processing & PRF] Parsing TREC-8 Topics (401-450)...");
                Path topicsPath = Paths.get("topics");
                TopicParser topicParser = new TopicParser();

                List<Topic> topics;
                if (topicsPath.toFile().exists()) {
                    topics = topicParser.parseFile(topicsPath);
                    System.out.printf("  -> Successfully parsed %d topics from %s%n", topics.size(), topicsPath);
                } else {
                    throw new IllegalStateException("Topics file not found: " + topicsPath.toAbsolutePath());
                }

                TopicQueryFormulator formulator = new TopicQueryFormulator(indexManager.getAnalyzer());
                PseudoRelevanceFeedback prf = new PseudoRelevanceFeedback(indexManager.getAnalyzer());

                // Demonstrate Task 3 features on Topic 401
                Topic demoTopic = topics.get(0); // 401: foreign minorities, Germany
                System.out.println("\n---Topic Formulation & Filtering on Topic #" + demoTopic.id() + " ---");
                System.out.println("  Raw Title       : " + demoTopic.title());
                System.out.println("  Raw Description : " + demoTopic.description());
                System.out.println("  Raw Narrative   : " + demoTopic.narrative());

                String queryTitleOnly = formulator.buildQueryText(demoTopic, QueryStrategy.TITLE_ONLY);
                String queryTitleDesc = formulator.buildQueryText(demoTopic, QueryStrategy.TITLE_DESC);
                String queryFilteredNarr = formulator.buildQueryText(demoTopic, QueryStrategy.TITLE_DESC_NARR);

                System.out.println("\n  [Strategy 1: TITLE_ONLY]      -> " + queryTitleOnly);
                System.out.println("  [Strategy 2: TITLE_DESC]      -> " + queryTitleDesc);
                System.out.println("  [Strategy 3: TITLE_DESC_NARR] -> " + queryFilteredNarr);
                System.out.println("  (Notice: negative statements like 'immigration difficulties is not relevant' were stripped!)");

                // Execute baseline query
                Query baselineQuery = formulator.formulateLuceneQuery(demoTopic, QueryStrategy.TITLE_DESC);
                System.out.println("\n  Parsed Lucene Query (Multi-field boosted):");
                System.out.println("  -> " + baselineQuery);

                // Apply Pseudo-Relevance Feedback (PRF / Blind Feedback)
                System.out.println("\n--- Applying Pseudo-Relevance Feedback (PRF Expansion) ---");
                PseudoRelevanceFeedback.PRFResult prfResult = prf.expandQuery(searcher, baselineQuery);

                System.out.println("  Expanded Query with PRF Boosts:");
                System.out.println("  -> " + prfResult.expandedQuery());
                System.out.println("  Top Expansion Terms Extracted (TF-IDF Scored):");
                for (PseudoRelevanceFeedback.ExpandedTerm term : prfResult.expansionTerms()) {
                    System.out.printf("     * '%s' (weight = %.4f)%n", term.term(), term.weight());
                }

                // ---------------------------------------------------------------------
                // Execute Retrieval & Export Official TREC Run
                // ---------------------------------------------------------------------
                System.out.println("\n[Retrieval & Run Export] Executing batch retrieval & exporting run files...");
                TopicQueryRunner.RunResult runResult = TopicQueryRunner.run(
                        searcher,
                        topics,
                        formulator,
                        prf,
                        1000,
                        Paths.get("results/run_bm25_baseline.txt"),
                        Paths.get("results/run_bm25_prf.txt"));

                System.out.printf("  -> Exported %d lines to results/run_bm25_baseline.txt%n",
                        runResult.baselineLines());
                System.out.printf("  -> Exported %d lines to results/run_bm25_prf.txt%n",
                        runResult.prfLines());

                System.out.println("\nSample TREC output lines (compatible with NIST trec_eval):");
                for (String line : runResult.prfSampleLines()) {
                    System.out.println("  " + line);
                }

                System.out.println("\n================================================================================");
                System.out.println("   Pipeline executed successfully! Clean build and ready for teammates.        ");
                System.out.println("================================================================================");
            }
        } catch (Exception e) {
            System.err.println("Pipeline failed: " + e.getMessage());
            e.printStackTrace(System.err);
            System.exit(1);
        }
    }

}
