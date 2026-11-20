package ie.tcd.cs7is3.retrieval;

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
import java.util.List;
import java.util.Locale;

/**
 * Executes topic queries and writes TREC-compatible run files.
 *
 * <p>Each topic produces a baseline run and a pseudo-relevance-feedback run. The runner owns
 * retrieval and output formatting so the application only coordinates indexing and topic setup.
 */
public final class TopicQueryRunner {

    public record RunResult(int baselineLines, int prfLines, List<String> prfSampleLines) {
    }

    private TopicQueryRunner() {
    }

    // Backward-compatible default
    public static RunResult run(
            IndexSearcher searcher,
            List<Topic> topics,
            TopicQueryFormulator formulator,
            PseudoRelevanceFeedback prf,
            int topN,
            Path baselineRunFile,
            Path prfRunFile) throws IOException, ParseException {
        return run(searcher, "BM25_TITLE_DESC", "BM25_PRF_EXPANDED",
                topics, formulator, prf, topN, baselineRunFile, prfRunFile);
    }
    // Flexible runner for ANY retrieval model
    public static RunResult run(
            IndexSearcher searcher,
            String baselineTag,
            String prfTag,
            List<Topic> topics,
            TopicQueryFormulator formulator,
            PseudoRelevanceFeedback prf,
            int topN,
            Path baselineRunFile,
            Path prfRunFile) throws IOException, ParseException {
        createParentDirectory(baselineRunFile);
        createParentDirectory(prfRunFile);
        int baselineLines = 0;
        int prfLines = 0;
        List<String> prfSampleLines = new ArrayList<>(3);
        StoredFields storedFields = searcher.storedFields();
        try (BufferedWriter baselineWriter = Files.newBufferedWriter(baselineRunFile, StandardCharsets.UTF_8);
             BufferedWriter prfWriter = Files.newBufferedWriter(prfRunFile, StandardCharsets.UTF_8)) {
            for (Topic topic : topics) {
                Query baselineQuery = formulator.formulateLuceneQuery(topic, QueryStrategy.TITLE_DESC);
                baselineLines += writeTopicResults(
                        searcher, storedFields, baselineQuery, topic.id(), topN, baselineTag, baselineWriter, null);
                PseudoRelevanceFeedback.PRFResult expanded = prf.expandQuery(searcher, baselineQuery);
                prfLines += writeTopicResults(
                        searcher, storedFields, expanded.expandedQuery(), topic.id(), topN,
                        prfTag, prfWriter, prfSampleLines);
            }
        }
        return new RunResult(baselineLines, prfLines, List.copyOf(prfSampleLines));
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
            String docno = document.get("docno");
            if (docno == null) {
                throw new IOException("Index document has no stored 'docno' field");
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
