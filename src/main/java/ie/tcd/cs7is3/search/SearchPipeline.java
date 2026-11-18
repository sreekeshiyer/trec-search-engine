package ie.tcd.cs7is3.search;

import ie.tcd.cs7is3.model.Topic;
import org.apache.lucene.document.Document;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class SearchPipeline {

    public record SearchHit(String topicId, String docno, int rank, float score, String runTag) {
        public String toTrecLine() {
            return String.format("%s Q0 %s %d %.6f %s", topicId, docno, rank, score, runTag);
        }
    }

    /**
     * Executes a query for a given topic and returns top ranked hits.
     *
     * @param searcher The Lucene IndexSearcher.
     * @param topic    The target TREC topic.
     * @param query    The formulated/expanded Lucene Query.
     * @param maxHits  Maximum documents to retrieve (e.g. 1000 for TREC recall).
     * @param runTag   System run identifier (e.g., BM25_PRF_EXPANDED).
     * @return List of ranked search hits.
     * @throws IOException If index search fails.
     */
    public List<SearchHit> searchTopic(
            IndexSearcher searcher,
            Topic topic,
            Query query,
            int maxHits,
            String runTag) throws IOException {

        TopDocs topDocs = searcher.search(query, maxHits);
        ScoreDoc[] scoreDocs = topDocs.scoreDocs;

        List<SearchHit> hits = new ArrayList<>();
        for (int rank = 0; rank < scoreDocs.length; rank++) {
            ScoreDoc sDoc = scoreDocs[rank];
            Document doc = searcher.storedFields().document(sDoc.doc);
            String docno = doc.get("docno");

            hits.add(new SearchHit(topic.id(), docno, rank + 1, sDoc.score, runTag));
        }

        return hits;
    }

    /**
     * Writes search hits to a standard 6-column TREC-formatted run file.
     *
     * @param hits       List of search hits across all topics.
     * @param outputFile Path to the output run file.
     * @return Total lines written.
     * @throws IOException If file writing fails.
     */
    public int exportTrecRunFile(List<SearchHit> hits, File outputFile) throws IOException {
        if (outputFile.getParentFile() != null && !outputFile.getParentFile().exists()) {
            outputFile.getParentFile().mkdirs();
        }

        int count = 0;
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile))) {
            for (SearchHit hit : hits) {
                writer.write(hit.toTrecLine());
                writer.newLine();
                count++;
            }
            writer.flush();
        }
        return count;
    }
}
