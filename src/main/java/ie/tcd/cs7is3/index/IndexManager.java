package ie.tcd.cs7is3.index;

import ie.tcd.cs7is3.model.ParsedDocument;
import ie.tcd.cs7is3.ingest.CorpusReader;
import ie.tcd.cs7is3.ingest.TrecDocument;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.search.similarities.Similarity;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public class IndexManager implements AutoCloseable {

    private final Analyzer analyzer;
    private final Similarity similarity;
    private final Directory directory;
    private DirectoryReader directoryReader;
    private IndexSearcher indexSearcher;

    /**
     * Initializes with an in-memory directory (ideal for fast test cycles and PRF evaluation).
     */
    public IndexManager() {
        this(new StandardAnalyzer(), new BM25Similarity(), new ByteBuffersDirectory());
    }

    /**
     * Initializes a disk-backed index with the default analyzer and BM25 model.
     * Use this constructor for the full TREC collection so indexed terms are not retained on the heap.
     */
    public IndexManager(Path indexPath) throws IOException {
        this(indexPath, new StandardAnalyzer(), new BM25Similarity());
    }

    /**
     * Initializes with a disk-backed directory for the full TREC corpus.
     */
    public IndexManager(Path indexPath, Analyzer analyzer, Similarity similarity) throws IOException {
        this(analyzer, similarity, FSDirectory.open(indexPath));
    }

    public IndexManager(Analyzer analyzer, Similarity similarity, Directory directory) {
        this.analyzer = analyzer;
        this.similarity = similarity;
        this.directory = directory;
    }

    /**
     * Indexes a list of parsed documents into the Lucene directory.
     *
     * @param documents The list of documents produced by Task 1.
     * @throws IOException If indexing fails.
     */
    public void buildIndex(List<ParsedDocument> documents) throws IOException {
        IndexWriterConfig config = createWriterConfig();

        try (IndexWriter writer = new IndexWriter(directory, config)) {
            for (ParsedDocument pDoc : documents) {
                addParsedDocument(writer, pDoc);
            }
            writer.commit();
        }

        refreshSearcher();
    }

    /**
     * Memory-safe indexing: streams documents directly from the corpus directory into IndexWriter.
     * Prevents heap Out-Of-Memory errors when indexing the full 528k documents.
     *
     * @param corpusDir Path to the corpus root containing ft, fr94, fbis, latimes.
     * @return Total documents indexed.
     * @throws IOException If indexing fails.
     */
    public long buildIndexFromCorpus(Path corpusDir) throws IOException {
        IndexWriterConfig config = createWriterConfig();
        // Keep the indexing buffer bounded; the index itself is disk-backed for full-corpus runs.
        config.setRAMBufferSizeMB(64.0);

        long[] indexedCount = new long[]{0};

        try (IndexWriter writer = new IndexWriter(directory, config)) {
            new CorpusReader(corpusDir).forEachDocument(trecDocument -> {
                try {
                    addTrecDocument(writer, trecDocument);
                    indexedCount[0]++;
                    if (indexedCount[0] % 50000 == 0) {
                        System.out.printf("  [Indexer] Indexed %,d documents...%n", indexedCount[0]);
                    }
                } catch (IOException e) {
                    throw new RuntimeException("Error writing document: " + trecDocument.docno(), e);
                }
            });
            writer.commit();
        }

        refreshSearcher();
        return indexedCount[0];
    }

    private IndexWriterConfig createWriterConfig() {
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setSimilarity(similarity);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
        return config;
    }

    private void addParsedDocument(IndexWriter writer, ParsedDocument pDoc) throws IOException {
        Document doc = new Document();

        // DOCNO must be stored as an untokenized StringField for exact QRels matching
        doc.add(new StringField("docno", pDoc.docno(), Field.Store.YES));

        if (pDoc.title() != null && !pDoc.title().isBlank()) {
            doc.add(new TextField("title", pDoc.title(), Field.Store.YES));
        }
        if (pDoc.headline() != null && !pDoc.headline().isBlank()) {
            doc.add(new TextField("headline", pDoc.headline(), Field.Store.YES));
        }
        if (pDoc.content() != null && !pDoc.content().isBlank()) {
            doc.add(new TextField("content", pDoc.content(), Field.Store.YES));
        }

        writer.addDocument(doc);
    }

    private void addTrecDocument(IndexWriter writer, TrecDocument trecDocument) throws IOException {
        Document doc = new Document();

        doc.add(new StringField("docno", trecDocument.docno(), Field.Store.YES));

        // Fall back to "partOf" for FR94 continuation notices
        String title = !trecDocument.title().isBlank() 
            ? trecDocument.title() 
            : trecDocument.extra("partOf");

        if (!title.isBlank()) {
            doc.add(new TextField("title", trecDocument.title(), Field.Store.YES));
            doc.add(new TextField("headline", trecDocument.title(), Field.Store.YES));
        }
        if (!trecDocument.byline().isBlank()) {
            doc.add(new TextField("author", trecDocument.byline(), Field.Store.YES));
        }
        if (!trecDocument.text().isBlank()) {
            doc.add(new TextField("content", trecDocument.text(), Field.Store.YES));
        }

        writer.addDocument(doc);
    }

    private void refreshSearcher() throws IOException {
        if (directoryReader != null) {
            directoryReader.close();
        }
        this.directoryReader = DirectoryReader.open(directory);
        this.indexSearcher = new IndexSearcher(directoryReader);
        this.indexSearcher.setSimilarity(similarity);
    }

    public IndexSearcher getIndexSearcher() {
        if (indexSearcher == null) {
            throw new IllegalStateException("Index has not been built yet. Call buildIndex() first.");
        }
        return indexSearcher;
    }

    public Analyzer getAnalyzer() {
        return analyzer;
    }

    public Similarity getSimilarity() {
        return similarity;
    }

    @Override
    public void close() throws IOException {
        if (directoryReader != null) {
            directoryReader.close();
        }
        directory.close();
    }
}
