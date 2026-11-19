package ie.tcd.cs7is3.index;

import ie.tcd.cs7is3.ingest.TrecDocument;
import ie.tcd.cs7is3.model.ParsedDocument;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;

/** Defines the field names and Lucene document mappings. */
public final class IndexSchema {

    public static final String DOCNO = "docno";
    public static final String TITLE = "title";
    public static final String HEADLINE = "headline";
    public static final String CONTENT = "content";
    public static final String BYLINE = "byline";
    public static final String SOURCE = "source";
    public static final String DATE = "date";

    private IndexSchema() {}

    // This is the main path, using Role 1 parsers. It builds a document with the following fields
    public static Document toLuceneDocument(TrecDocument source) {
        Document document = baseDocument(source.docno());
        addText(document, TITLE, source.title());
        addText(document, CONTENT, source.text());
        addText(document, BYLINE, source.byline());
        addExact(document, SOURCE, source.source().name());
        addExact(document, DATE, source.date());
        return document;
    }

    // Adapter for the earlier parser model, which keeps title and headline separately.
    public static Document toLuceneDocument(ParsedDocument source) {
        Document document = baseDocument(source.docno());
        addText(document, TITLE, source.title());
        addText(document, HEADLINE, source.headline());
        addText(document, CONTENT, source.content());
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
