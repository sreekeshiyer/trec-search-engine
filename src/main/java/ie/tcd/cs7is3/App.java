package ie.tcd.cs7is3;

import ie.tcd.cs7is3.index.IndexManager;
import ie.tcd.cs7is3.model.ParsedDocument;
import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.parser.DocumentParser;
import ie.tcd.cs7is3.search.SearchPipeline;
import ie.tcd.cs7is3.topic.PseudoRelevanceFeedback;
import ie.tcd.cs7is3.topic.QueryStrategy;
import ie.tcd.cs7is3.topic.TopicParser;
import ie.tcd.cs7is3.topic.TopicQueryFormulator;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * End-to-end integration driver for the TREC Search Engine.
 *
 * <p>Integrates:
 * <ul>
 *   <li>{@link DocumentParser} - Production SGML parser handling ft, fr94, fbis, and latimes.</li>
 *   <li>{@link IndexManager} - Lucene index building with exact DOCNO StringField preservation.</li>
 *   <li>
 *       {@link TopicParser}, {@link TopicQueryFormulator}, and {@link PseudoRelevanceFeedback} -
 *       Topic parsing, 3 query formulation strategies, narrative negative filtering, and PRF expansion.
 *   </li>
 *   <li> {@link SearchPipeline} - BM25 search and 6-column TREC run file export for trec_eval.</li>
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
            System.out.println("[TASK 1: Corpus Ingestion] Initializing document parser...");
            DocumentParser docParser = new DocumentParser();

            // Quick sanity check parsing the exact Financial Times SGML structure
            List<ParsedDocument> snippetDocs = docParser.parseString(getSampleFtSgmlSnippet());
            if (!snippetDocs.isEmpty()) {
                ParsedDocument testDoc = snippetDocs.get(0);
                System.out.printf("  -> Verified SGML Parser on test snippet: DOCNO='%s', HEADLINE='%s'%n",
                        testDoc.docno(), testDoc.headline());
            }

            // Path to your raw search collection directory
            Path corpusDir = args.length > 0 ? Paths.get(args[0]) : Paths.get("data/corpus");

            // -------------------------------------------------------------------------
            // STEP 2: Task 2 - Build Lucene Index with Standard Schema
            // -------------------------------------------------------------------------
            System.out.println("\n[TASK 2: Indexing Architecture] Building Lucene index schema...");
            try (IndexManager indexManager = new IndexManager()) {
                // Stream documents directly from the corpus directory into IndexWriter
                long indexedDocs = indexManager.buildIndexFromCorpus(corpusDir, docParser);
                System.out.printf("  -> Lucene index built successfully with %,d documents.%n", indexedDocs);
                IndexSearcher searcher = indexManager.getIndexSearcher();

                // ---------------------------------------------------------------------
                // STEP 3: Task 3 - Topic Parsing, Query Formulation & PRF Expansion
                // ---------------------------------------------------------------------
                System.out.println("\n[TASK 3: Topic Processing & PRF] Parsing TREC-8 Topics (401-450)...");
                Path topicsPath = Paths.get("data/topics/topics.401-450");
                TopicParser topicParser = new TopicParser();

                List<Topic> topics;
                if (topicsPath.toFile().exists()) {
                    topics = topicParser.parseFile(topicsPath);
                    System.out.printf("  -> Successfully parsed %d topics from %s%n", topics.size(), topicsPath);
                } else {
                    System.out.println("  -> topics file not found on disk; falling back to sample topic string.");
                    topics = topicParser.parseString(getFallbackTopicString());
                }

                TopicQueryFormulator formulator = new TopicQueryFormulator(indexManager.getAnalyzer());
                PseudoRelevanceFeedback prf = new PseudoRelevanceFeedback(indexManager.getAnalyzer());

                // Demonstrate Task 3 features on Topic 401
                Topic demoTopic = topics.get(0); // 401: foreign minorities, Germany
                System.out.println("\n--- [TASK 3 DEMO] Topic Formulation & Filtering on Topic #" + demoTopic.id() + " ---");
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
                System.out.println("\n--- [TASK 3 DEMO] Applying Pseudo-Relevance Feedback (PRF Expansion) ---");
                PseudoRelevanceFeedback.PRFResult prfResult = prf.expandQuery(searcher, baselineQuery);

                System.out.println("  Expanded Query with PRF Boosts:");
                System.out.println("  -> " + prfResult.expandedQuery());
                System.out.println("  Top Expansion Terms Extracted (TF-IDF Scored):");
                for (PseudoRelevanceFeedback.ExpandedTerm term : prfResult.expansionTerms()) {
                    System.out.printf("     * '%s' (weight = %.4f)%n", term.term(), term.weight());
                }

                // ---------------------------------------------------------------------
                // STEP 4: Task 4 - Execute Retrieval & Export Official TREC Run
                // ---------------------------------------------------------------------
                System.out.println("\n[TASK 4: Retrieval & Run Export] Executing batch retrieval & exporting run files...");
                SearchPipeline searchPipeline = new SearchPipeline();
                List<SearchPipeline.SearchHit> allBaselineHits = new ArrayList<>();
                List<SearchPipeline.SearchHit> allPrfHits = new ArrayList<>();

                for (Topic topic : topics) {
                    Query bQuery = formulator.formulateLuceneQuery(topic, QueryStrategy.TITLE_DESC);
                    List<SearchPipeline.SearchHit> bHits = searchPipeline.searchTopic(
                            searcher, topic, bQuery, 1000, "BM25_TITLE_DESC");
                    allBaselineHits.addAll(bHits);

                    PseudoRelevanceFeedback.PRFResult expanded = prf.expandQuery(searcher, bQuery);
                    List<SearchPipeline.SearchHit> prfHits = searchPipeline.searchTopic(
                            searcher, topic, expanded.expandedQuery(), 1000, "BM25_PRF_EXPANDED");
                    allPrfHits.addAll(prfHits);
                }

                File baselineRunFile = new File("results/run_bm25_baseline.txt");
                File prfRunFile = new File("results/run_bm25_prf.txt");

                int baselineLines = searchPipeline.exportTrecRunFile(allBaselineHits, baselineRunFile);
                int prfLines = searchPipeline.exportTrecRunFile(allPrfHits, prfRunFile);

                System.out.printf("  -> Exported %d lines to %s%n", baselineLines, baselineRunFile.getPath());
                System.out.printf("  -> Exported %d lines to %s%n", prfLines, prfRunFile.getPath());

                System.out.println("\nSample TREC output lines (compatible with NIST trec_eval):");
                for (int i = 0; i < Math.min(3, allPrfHits.size()); i++) {
                    System.out.println("  " + allPrfHits.get(i).toTrecLine());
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

    private static String getSampleFtSgmlSnippet() {
        return """
               <DOC>
               <DOCNO>FT922-400</DOCNO>
               <PROFILE>_AN-CF0AFAD1FT</PROFILE>
               <DATE>920627
               </DATE>
               <HEADLINE>
               FT  27 JUN 92 / MPs see danger in BT vans' grey paint scheme
               </HEADLINE>
               <BYLINE>
                  By DAVID OWEN
               </BYLINE>
               <TEXT>
               IT IS the largest fleet of commercial vehicles in Europe. But is it the
               right colour?
               British Telecom is in the process of repainting about 70,000 yellow cars and
               vans grey.
               </TEXT>
               <PUB>The Financial Times
               </PUB>
               <PAGE>
               London Page 4
               </PAGE>
               </DOC>
               """;
    }

    private static String getFallbackTopicString() {
        return """
               <top>
               <num> Number: 401
               <title> foreign minorities, Germany
               <desc> Description:
               What language and cultural differences impede the integration of foreign minorities in Germany?
               <narr> Narrative:
               A relevant document will focus on the causes of the lack of integration in a significant way; that is, the mere mention of immigration difficulties is not relevant.
               </top>
               """;
    }
}
