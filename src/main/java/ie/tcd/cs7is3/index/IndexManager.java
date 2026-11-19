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

/**
 * Builds a Lucene index from the assignment corpus using {@link IndexSchema}.
 * The supplied analyzer is owned by this manager and is used for every indexed text field.
 */
public final class IndexManager implements AutoCloseable {

    private final Analyzer analyzer;
    private final Directory directory;
    private final IndexWriter writer;
    private DirectoryReader reader;

    /** Default index location and experimental news Porter analyzer. */
    public IndexManager() throws IOException {
        this(Path.of("index"), AnalyzerFactory.create("news-porter"));
    }

    public IndexManager(Path indexPath, Analyzer analyzer) throws IOException {
        if (analyzer == null) {
            throw new IllegalArgumentException("Analyzer cannot be null.");
        }
        this.analyzer = analyzer;
        this.directory = FSDirectory.open(indexPath);
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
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

    /**
     * Indexes all supported TREC collections, parsing files concurrently.
     * The index is recreated each time this method is called.
     */
    public long buildIndex(Path corpusDir, int threads) throws IOException {
        writer.deleteAll();
        CorpusReader corpusReader = new CorpusReader(corpusDir);
        try {
            long count = corpusReader.forEachDocumentParallel(this::addDocumentUnchecked, threads);
            refreshSearcher();
            return count;
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    /**
     * Compatibility entry point for the earlier {@link DocumentParser} implementation.
     */
    public long buildIndexFromCorpus(Path corpusDir, DocumentParser parser) throws IOException {
        writer.deleteAll();
        try {
            long count = parser.streamCorpus(corpusDir, this::addParsedDocumentUnchecked);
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

    private void addDocumentUnchecked(TrecDocument source) {
        addUnchecked(IndexSchema.toLuceneDocument(source));
    }

    private void addParsedDocumentUnchecked(ParsedDocument source) {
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
