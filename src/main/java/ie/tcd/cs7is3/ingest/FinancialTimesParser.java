package ie.tcd.cs7is3.ingest;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Financial Times 1991-1994 (folders ft/ft911 ... ft/ft944).
 *
 * <pre>
 * &lt;DOC&gt;
 * &lt;DOCNO&gt;FT911-1&lt;/DOCNO&gt;
 * &lt;PROFILE&gt;AN-BEOA7AAIFT&lt;/PROFILE&gt;
 * &lt;DATE&gt;910514&lt;/DATE&gt;
 * &lt;HEADLINE&gt;FT  14 MAY 91 / International Company News: Contigas plans ...&lt;/HEADLINE&gt;
 * &lt;BYLINE&gt;By DAVID GOODHART&lt;/BYLINE&gt;
 * &lt;DATELINE&gt;BONN&lt;/DATELINE&gt;
 * &lt;TEXT&gt; ... &lt;/TEXT&gt;
 * &lt;PUB&gt;The Financial Times&lt;/PUB&gt;
 * &lt;PAGE&gt;International Page 24&lt;/PAGE&gt;
 * &lt;/DOC&gt;
 * </pre>
 */
public class FinancialTimesParser extends TrecParser {

    /** Every FT headline starts with "FT  14 MAY 91 / " - the same date again, so it is noise for search. */
    private static final Pattern HEADLINE_PREFIX =
            Pattern.compile("^FT\\s+\\d{1,2}\\s+[A-Za-z]{3}\\s+\\d{2}\\s*/\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern BY_PREFIX = Pattern.compile("^By\\s+", Pattern.CASE_INSENSITIVE);

    @Override
    public Source source() {
        return Source.FT;
    }

    @Override
    protected TrecDocument parseDocument(String block) {
        String docno = docno(block);

        String rawDate = cleanElement(block, "DATE");   // e.g. 910514 = 14 May 1991
        String date = rawDate.matches("\\d{6}")
                ? isoDateTwoDigitYear(rawDate.substring(0, 2), rawDate.substring(2, 4), rawDate.substring(4, 6))
                : "";

        String title = HEADLINE_PREFIX.matcher(cleanElement(block, "HEADLINE")).replaceFirst("");
        String byline = BY_PREFIX.matcher(cleanElement(block, "BYLINE")).replaceFirst("");
        String text = cleanElement(block, "TEXT");

        Map<String, String> extras = new HashMap<>();
        putIfPresent(extras, "dateline", cleanElement(block, "DATELINE"));
        putIfPresent(extras, "page", cleanElement(block, "PAGE"));

        return new TrecDocument(docno, Source.FT, date, title, byline, text, extras);
    }

    static void putIfPresent(Map<String, String> map, String key, String value) {
        if (value != null && !value.isEmpty()) map.put(key, value);
    }
}
