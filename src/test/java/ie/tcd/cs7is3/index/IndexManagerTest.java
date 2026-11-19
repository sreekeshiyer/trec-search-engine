package ie.tcd.cs7is3.index;

import ie.tcd.cs7is3.retrieval.AnalyzerFactory;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

        try (IndexManager index = new IndexManager(
                tempDir.resolve("index"), AnalyzerFactory.create("news-porter"))) {
            assertEquals(1, index.buildIndex(corpusDir, 1));

            IndexSearcher searcher = index.getIndexSearcher();
            int hit = searcher.search(new TermQuery(new Term(IndexSchema.CONTENT, "market")), 1)
                    .scoreDocs[0].doc;
            assertEquals("FT911-1", searcher.storedFields().document(hit).get(IndexSchema.DOCNO));
        }
    }
}
