package ie.tcd.cs7is3.retrieval;

import ie.tcd.cs7is3.index.IndexSchema;
import ie.tcd.cs7is3.model.Topic;
import ie.tcd.cs7is3.topic.PseudoRelevanceFeedback;
import ie.tcd.cs7is3.topic.QueryStrategy;
import ie.tcd.cs7is3.topic.TopicQueryFormulator;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Executes topic queries and writes TREC-compatible run files
 * ({@code topicId Q0 docno rank score runTag}).
 *
 * <p>Each topic produces a baseline run and a pseudo-relevance-feedback run. Results are streamed
 * to the run files topic by topic, so memory use does not grow with the number of topics.
 */
public final class TopicQueryRunner {

    /**
     * Summary of one call.
     *
     * @param baselineLines  lines written to the baseline run file
     * @param prfLines       lines written to the PRF run file
     * @param hitsPerTopic   PRF hits per topic id, in topic order (to check every topic got results)
     * @param prfSampleLines the first few PRF lines, for display
     */
    public record RunResult(int baselineLines, int prfLines, Map<String, Integer> hitsPerTopic,
                            List<String> prfSampleLines) {
    }

    private TopicQueryRunner() {
    }

    public static RunResult run(
            IndexSearcher searcher,
            List<Topic> topics,
            TopicQueryFormulator formulator,
            PseudoRelevanceFeedback prf,
            QueryStrategy strategy,
            int topN,
            String runTagPrefix,
            Path baselineRunFile,
            Path prfRunFile) throws IOException, ParseException {
        createParentDirectory(baselineRunFile);
        createParentDirectory(prfRunFile);

        int baselineLines = 0;
        int prfLines = 0;
        Map<String, Integer> hitsPerTopic = new LinkedHashMap<>();
        List<String> prfSampleLines = new ArrayList<>(3);
        StoredFields storedFields = searcher.storedFields();
        String baselineTag = runTagPrefix + "_" + strategy;
        String prfTag = runTagPrefix + "_" + strategy + "_PRF";

        try (BufferedWriter baselineWriter = Files.newBufferedWriter(baselineRunFile, StandardCharsets.UTF_8);
             BufferedWriter prfWriter = Files.newBufferedWriter(prfRunFile, StandardCharsets.UTF_8)) {
            for (Topic topic : topics) {
                Query baselineQuery = formulator.formulateLuceneQuery(topic, strategy);
                baselineLines += writeTopicResults(
                        searcher, storedFields, baselineQuery, topic.id(), topN, baselineTag, baselineWriter, null);

                PseudoRelevanceFeedback.PRFResult expanded = prf.expandQuery(searcher, baselineQuery);
                int n = writeTopicResults(
                        searcher, storedFields, expanded.expandedQuery(), topic.id(), topN,
                        prfTag, prfWriter, prfSampleLines);
                prfLines += n;
                hitsPerTopic.put(topic.id(), n);
            }
        }

        return new RunResult(baselineLines, prfLines, hitsPerTopic, List.copyOf(prfSampleLines));
    }

    private static int writeTopicResults(
            IndexSearcher searcher,
            StoredFields storedFields,
            Query query,
            String topicId,
            int topN,
            String runTag,
            BufferedWriter writer,
            List<String> sampleLines) throws IOException {
        ScoreDoc[] scoreDocs = searcher.search(query, topN).scoreDocs;
        for (int i = 0; i < scoreDocs.length; i++) {
            Document document = storedFields.document(scoreDocs[i].doc);
            String docno = document.get(IndexSchema.DOCNO);
            if (docno == null) {
                throw new IOException("Index document has no stored '" + IndexSchema.DOCNO + "' field");
            }

            String line = String.format(Locale.ROOT, "%s Q0 %s %d %.6f %s",
                    topicId, docno, i + 1, scoreDocs[i].score, runTag);
            writer.write(line);
            writer.newLine();
            if (sampleLines != null && sampleLines.size() < 3) {
                sampleLines.add(line);
            }
        }
        return scoreDocs.length;
    }

    private static void createParentDirectory(Path runFile) throws IOException {
        Path parent = runFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }
}
