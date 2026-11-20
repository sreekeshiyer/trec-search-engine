package ie.tcd.cs7is3.index;

import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IndexManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void batchBuildIndexesParsedArticlesWithSelectedAnalyzer() throws Exception {
        Path corpusDir = tempDir.resolve("corpus");
        Path ftDir = Files.createDirectories(corpusDir.resolve("ft"));
        Files.writeString(ftDir.resolve("article.sgml"), """
                <DOC>
                <DOCNO>FT911-1</DOCNO>
                <DATE>910514</DATE>
                <HEADLINE>Running Ponies</HEADLINE>
                <TEXT>Markets are running quickly.</TEXT>
                </DOC>
                """);
        Path indexDir = tempDir.resolve("index");

        try (IndexManager index = new IndexManager(indexDir, "news-porter")) {
            assertEquals(1, index.buildIndex(corpusDir, 1));

            IndexSearcher searcher = index.getIndexSearcher();
            int hit = searcher.search(new TermQuery(new Term(IndexSchema.CONTENT, "market")), 1)
                    .scoreDocs[0].doc;
            assertEquals("FT911-1", searcher.storedFields().document(hit).get(IndexSchema.DOCNO));
            assertEquals("Running Ponies", searcher.storedFields().document(hit).get(IndexSchema.TITLE));
        }

        // the analyzer that built the index is recorded in the commit
        try (FSDirectory dir = FSDirectory.open(indexDir);
             DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals("news-porter", IndexManager.analyzerOf(reader));
        }
    }

    @Test
    void missingCorpusFolderIsAnError() throws Exception {
        try (IndexManager index = new IndexManager(tempDir.resolve("index"), "standard")) {
            assertThrows(IOException.class, () -> index.buildIndex(tempDir.resolve("no-such-folder"), 1));
        }
    }
}
