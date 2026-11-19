package ie.tcd.cs7is3.index;

import org.apache.lucene.analysis.core.WhitespaceAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.index.Term;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexSchemaTest {

    @Test
    void docnoIsStoredAndIndexedAsAnExactIdentifier() throws Exception {
        String docno = "LA010189-0001";
        Document document = IndexSchema.toLuceneDocument(
                new ie.tcd.cs7is3.model.ParsedDocument(docno, "Title", "Headline", "Article text"));

        assertEquals(docno, document.get(IndexSchema.DOCNO));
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
