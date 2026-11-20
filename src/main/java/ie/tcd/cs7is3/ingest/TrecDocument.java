package ie.tcd.cs7is3.ingest;

import java.util.Map;
import java.util.Objects;

/**
 * One parsed document, the same shape for all four collections.
 *
 * <p>All text fields are already cleaned (no SGML tags or comments, entities decoded, whitespace
 * collapsed) but keep their original case and punctuation: lower-casing, stop words and stemming are
 * the analyzer's job (Role 2). Missing fields are empty strings, never {@code null}.
 *
 * @param docno  the {@code <DOCNO>} value exactly as in the corpus (only surrounding spaces trimmed);
 *               this is what trec_eval matches against the qrels
 * @param source which collection the document came from
 * @param date   publication date as ISO {@code yyyy-MM-dd} when it can be parsed, otherwise ""
 * @param title  headline / document title
 * @param byline author line, if the collection has one
 * @param text   main body text
 * @param extras other useful source-specific fields (e.g. "section", "graphic", "agency", "summary")
 */
public record TrecDocument(String docno, Source source, String date, String title, String byline,
                           String text, Map<String, String> extras) {

    public TrecDocument {
        Objects.requireNonNull(docno, "docno");
        Objects.requireNonNull(source, "source");
        date = date == null ? "" : date;
        title = title == null ? "" : title;
        byline = byline == null ? "" : byline;
        text = text == null ? "" : text;
        extras = extras == null ? Map.of() : Map.copyOf(extras);
    }

    /** Title and body together, handy for a single catch-all search field. */
    public String titleAndText() {
        if (title.isEmpty()) return text;
        if (text.isEmpty()) return title;
        return title + "\n" + text;
    }

    public String extra(String key) {
        return extras.getOrDefault(key, "");
    }
}
