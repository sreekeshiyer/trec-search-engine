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

    /** Fields searched by default, used by the topic query formulator and PRF. */
    public static final String[] SEARCH_FIELDS = {TITLE, CONTENT};

    private IndexSchema() {}

    /** Maps a document parsed by the Role 1 parsers (ie.tcd.cs7is3.ingest) to a Lucene document. */
    public static Document toLuceneDocument(TrecDocument source) {
        Document document = baseDocument(source.docno());
        addText(document, TITLE, source.title());
        addText(document, CONTENT, contentOf(source));
        String lead = leadOf(source);
        if (!lead.isBlank()) {
            document.add(new TextField(LEAD, lead, Field.Store.NO));
        }
        addText(document, BYLINE, source.byline());
        addExact(document, SOURCE, source.source().name());
        addExact(document, DATE, source.date());
        return document;
    }

    /**
     * The searchable body: headline + text (as in standard TREC indexing, so a word that only appears in the
     * headline still matches), plus the LA Times photo captions and subject terms, which describe the article
     * and are the only text of ~4,000 graphic-only LA Times entries.
     */
    static String contentOf(TrecDocument source) {
        StringBuilder sb = new StringBuilder();
        append(sb, source.title());
        append(sb, source.text());
        if (source.source() == ie.tcd.cs7is3.ingest.Source.LATIMES) {
            append(sb, source.extra("graphic"));
            append(sb, source.extra("subject"));
        }
        return sb.toString();
    }

    /** Headline + first {@value #LEAD_WORDS} words of the body text. */
    static String leadOf(TrecDocument source) {
        StringBuilder sb = new StringBuilder();
        append(sb, source.title());
        String text = source.text();
        if (text != null && !text.isBlank()) {
            String[] words = text.trim().split("\\s+", LEAD_WORDS + 1);
            int n = Math.min(words.length, LEAD_WORDS);
            append(sb, String.join(" ", java.util.Arrays.asList(words).subList(0, n)));
        }
        return sb.toString();
    }

    private static void append(StringBuilder sb, String value) {
        if (value != null && !value.isBlank()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(value);
        }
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
