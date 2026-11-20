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
    /** Headline + body text (see {@link #contentOf}). Stored because pseudo-relevance feedback reads it back. */
    public static final String CONTENT = "content";
    /** Headline + the first {@value #LEAD_WORDS} words of the text: news articles state their topic up front. */
    public static final String LEAD = "lead";
    public static final int LEAD_WORDS = 120;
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
