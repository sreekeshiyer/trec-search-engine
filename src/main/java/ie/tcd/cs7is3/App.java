package ie.tcd.cs7is3;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;

import java.io.IOException;

/**
 * Minimal Apache Lucene boilerplate entry point for the TREC Search Engine.
 *
 * <p>Verifies that Lucene indexing, analysis, and BM25 search work end-to-end
 * using an in-memory directory before implementing full corpus parsing and
 * TREC evaluation pipelines.
 */
public class App {

    public static void main(String[] args) {
        System.out.println("TREC Search Engine (Apache Lucene 10.6.0 / Java 25)");

        try (Analyzer analyzer = new StandardAnalyzer();
             Directory directory = new ByteBuffersDirectory()) {

            // 1. Index sample boilerplate documents in memory
            IndexWriterConfig writerConfig = new IndexWriterConfig(analyzer);
            writerConfig.setSimilarity(new BM25Similarity());

            try (IndexWriter writer = new IndexWriter(directory, writerConfig)) {
                addSampleDocument(writer, "FT911-1",
                        "Financial Times report on European economic integration and trade.");
                addSampleDocument(writer, "LA010189-1",
                        "Los Angeles Times article covering information retrieval and news indexing.");
                writer.commit();
            }

            // 2. Search the in-memory index
            try (DirectoryReader reader = DirectoryReader.open(directory)) {
                IndexSearcher searcher = new IndexSearcher(reader);
                searcher.setSimilarity(new BM25Similarity());

                QueryParser parser = new QueryParser("content", analyzer);
                Query query = parser.parse("information retrieval indexing");

                TopDocs topDocs = searcher.search(query, 10);
                System.out.println("Total hits: " + topDocs.totalHits.value());

                for (ScoreDoc hit : topDocs.scoreDocs) {
                    Document doc = searcher.storedFields().document(hit.doc);
                    System.out.printf("DOCNO=%s | score=%.4f | content=%s%n",
                            doc.get("docno"), hit.score, doc.get("content"));
                }
            }
        } catch (IOException | ParseException e) {
            System.err.println("Lucene boilerplate failed: " + e.getMessage());
            e.printStackTrace(System.err);
            System.exit(1);
        }
    }

    private static void addSampleDocument(IndexWriter writer, String docno, String content) throws IOException {
        Document doc = new Document();
        doc.add(new StringField("docno", docno, Field.Store.YES));
        doc.add(new TextField("content", content, Field.Store.YES));
        writer.addDocument(doc);
    }
}
