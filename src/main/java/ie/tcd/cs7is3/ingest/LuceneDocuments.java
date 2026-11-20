package ie.tcd.cs7is3.ingest;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;

/** Converts a parsed TrecDocument into a Lucene Document using the field names agreed by the group. */
public final class LuceneDocuments {

    public static final String DOCNO = "docno";
    public static final String TITLE = "title";
    public static final String CONTENT = "content";

    private LuceneDocuments() {
    }

    public static Document of(TrecDocument doc) {
        Document d = new Document();
        d.add(new StringField(DOCNO, doc.docno(), Field.Store.YES));   // exact match, never analysed
        d.add(new TextField(TITLE, doc.title(), Field.Store.YES));     // stored for PRF
        d.add(new TextField(CONTENT, doc.text(), Field.Store.YES));    // stored for PRF
        return d;
    }
}
