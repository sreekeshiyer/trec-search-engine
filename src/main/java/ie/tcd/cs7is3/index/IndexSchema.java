package ie.tcd.cs7is3.index;

import ie.tcd.cs7is3.ingest.TrecDocument;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;

/**
 * The single place where index field names are defined. Every part of the pipeline
 * (indexing, topic queries, PRF, Part 4 retrieval) uses these constants.
 */
public final class IndexSchema {

    /** Exact TREC identifier: StringField, never analysed, stored for the run file. */
    public static final String DOCNO = "docno";
    /** Headline / title of the article (FT and LA headline, FR94 title, FBIS TI). */
    public static final String TITLE = "title";
    /** Body text. Stored because pseudo-relevance feedback reads it back. */
    public static final String CONTENT = "content";
    public static final String BYLINE = "byline";
    public static final String SOURCE = "source";
    public static final String DATE = "date";

    /** Fields searched by default, used by the topic query formulator and PRF. */
    public static final String[] SEARCH_FIELDS = {TITLE, CONTENT};

    private IndexSchema() {}

    /** Maps a document parsed by the Role 1 parsers (ie.tcd.cs7is3.ingest) to a Lucene document. */
    public static Document toLuceneDocument(TrecDocument source) {
        Document document = baseDocument(source.docno());
        addText(document, TITLE, source.title());
        addText(document, CONTENT, source.text());
        addText(document, BYLINE, source.byline());
        addExact(document, SOURCE, source.source().name());
        addExact(document, DATE, source.date());
        return document;
    }

    private static Document baseDocument(String docno) {
        if (docno == null || docno.isBlank()) {
            throw new IllegalArgumentException("A document must have a non-blank DOCNO.");
        }
        Document document = new Document();
        document.add(new StringField(DOCNO, docno, Field.Store.YES));
        return document;
    }

    private static void addText(Document document, String field, String value) {
        if (value != null && !value.isBlank()) {
            document.add(new TextField(field, value, Field.Store.YES));
        }
    }

    private static void addExact(Document document, String field, String value) {
        if (value != null && !value.isBlank()) {
            document.add(new StringField(field, value, Field.Store.YES));
        }
    }
}
