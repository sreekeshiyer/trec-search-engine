package ie.tcd.cs7is3.index;

import ie.tcd.cs7is3.ingest.CorpusReader;
import ie.tcd.cs7is3.ingest.TrecDocument;
import ie.tcd.cs7is3.model.ParsedDocument;
import ie.tcd.cs7is3.parser.DocumentParser;
import ie.tcd.cs7is3.retrieval.AnalyzerFactory;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Map;

/**
 * Builds a Lucene index from the assignment corpus using {@link IndexSchema}.
 * The supplied analyzer is owned by this manager and is used for every indexed text field.
 *
 * <p>The analyzer name is saved in the index commit (key {@value #ANALYZER_KEY}) so a later
 * search can check it uses the same analyzer that built the index.
 */
public final class IndexManager implements AutoCloseable {

    /** Commit user-data key that records which analyzer built the index. */
    public static final String ANALYZER_KEY = "analyzer";

    private final Analyzer analyzer;
    private final String analyzerName;
    private final Directory directory;
    private final IndexWriter writer;
    private DirectoryReader reader;

    /** Default index location and news Porter analyzer. */
    public IndexManager() throws IOException {
        this(Path.of("index"), "news-porter");
    }

    /** Index at {@code indexPath} with an analyzer from {@link AnalyzerFactory}. */
    public IndexManager(Path indexPath, String analyzerName) throws IOException {
        this(indexPath, AnalyzerFactory.create(analyzerName), analyzerName);
    }

    /** Index with a custom analyzer (the analyzer name is recorded as "custom"). */
    public IndexManager(Path indexPath, Analyzer analyzer) throws IOException {
        this(indexPath, analyzer, "custom");
    }

    private IndexManager(Path indexPath, Analyzer analyzer, String analyzerName) throws IOException {
        if (analyzer == null) {
            throw new IllegalArgumentException("Analyzer cannot be null.");
        }
        this.analyzer = analyzer;
        this.analyzerName = analyzerName;
        this.directory = FSDirectory.open(indexPath);
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
        config.setRAMBufferSizeMB(256);   // fewer, larger segments: much faster bulk indexing
        try {
            this.writer = new IndexWriter(directory, config);
        } catch (IOException e) {
            directory.close();
            analyzer.close();
            throw e;
        }
    }

    public Analyzer getAnalyzer() {
        return analyzer;
    }

    public String getAnalyzerName() {
        return analyzerName;
    }

    /**
     * Indexes all four TREC collections with the Role 1 parsers, parsing files concurrently.
     * The index is recreated each time this method is called.
     *
     * @throws IOException if the corpus folder is missing or contains no corpus files
     */
    public long buildIndex(Path corpusDir, int threads) throws IOException {
        writer.deleteAll();
        CorpusReader corpusReader = new CorpusReader(corpusDir);
        try {
            long count = corpusReader.forEachDocumentParallel(this::addDocumentUnchecked, threads);
            writer.setLiveCommitData(Map.of(ANALYZER_KEY, analyzerName).entrySet());
            refreshSearcher();
            return count;
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    /** Opens a searcher over all documents committed so far. */
    public IndexSearcher getIndexSearcher() throws IOException {
        refreshSearcher();
        return new IndexSearcher(reader);
    }

    /** The analyzer name stored in an existing index, or "" if it was not recorded. */
    public static String analyzerOf(DirectoryReader reader) throws IOException {
        return reader.getIndexCommit().getUserData().getOrDefault(ANALYZER_KEY, "");
    }

    private void addDocumentUnchecked(TrecDocument source) {
        addUnchecked(IndexSchema.toLuceneDocument(source));
    }

    private void addUnchecked(Document document) {
        try {
            writer.addDocument(document);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to add document to the Lucene index.", e);
        }
    }

    private void refreshSearcher() throws IOException {
        writer.commit();
        if (reader != null) {
            reader.close();
        }
        reader = DirectoryReader.open(writer);
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        if (reader != null) {
            try {
                reader.close();
            } catch (IOException e) {
                failure = e;
            }
        }
        try {
            writer.close();
        } catch (IOException e) {
            if (failure == null) failure = e;
            else failure.addSuppressed(e);
        }
        try {
            directory.close();
        } catch (IOException e) {
            if (failure == null) failure = e;
            else failure.addSuppressed(e);
        } finally {
            analyzer.close();
        }
        if (failure != null) {
            throw failure;
        }
    }
}
