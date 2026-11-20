package ie.tcd.cs7is3.index;

import ie.tcd.cs7is3.ingest.Source;
import ie.tcd.cs7is3.ingest.TrecDocument;
import org.apache.lucene.analysis.core.WhitespaceAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexSchemaTest {

    @Test
    void docnoIsStoredAndIndexedAsAnExactIdentifier() throws Exception {
        String docno = "LA010189-0001";
        Document document = IndexSchema.toLuceneDocument(new TrecDocument(
                docno, Source.LATIMES, "1989-01-01", "Title", "", "Article text", Map.of()));

        assertEquals(docno, document.get(IndexSchema.DOCNO));
        assertEquals("Title", document.get(IndexSchema.TITLE));
        assertEquals("Title\nArticle text", document.get(IndexSchema.CONTENT));   // headline + text, stored for PRF
        assertEquals("LATIMES", document.get(IndexSchema.SOURCE));
        assertNull(document.get(IndexSchema.BYLINE));                       // empty fields are omitted

        try (WhitespaceAnalyzer analyzer = new WhitespaceAnalyzer();
             ByteBuffersDirectory directory = new ByteBuffersDirectory();
             IndexWriter writer = new IndexWriter(directory, new IndexWriterConfig(analyzer))) {
            writer.addDocument(document);
            writer.commit();
            try (DirectoryReader reader = DirectoryReader.open(directory)) {
                IndexSearcher searcher = new IndexSearcher(reader);
                assertTrue(searcher.count(new TermQuery(new Term(IndexSchema.DOCNO, docno))) > 0);
                assertFalse(searcher.count(new TermQuery(new Term(IndexSchema.DOCNO, docno.toLowerCase()))) > 0);
            }
        }
    }
}
