package ie.tcd.cs7is3.ingest;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Los Angeles Times 1989-1990 (folder latimes, files la010189 ...). Every field's text is wrapped in
 * {@code <P>} paragraphs.
 *
 * <pre>
 * &lt;DOC&gt;
 * &lt;DOCNO&gt; LA010189-0001 &lt;/DOCNO&gt;
 * &lt;DOCID&gt; 1 &lt;/DOCID&gt;
 * &lt;DATE&gt;&lt;P&gt;January 1, 1989, Sunday, Home Edition&lt;/P&gt;&lt;/DATE&gt;
 * &lt;SECTION&gt;&lt;P&gt;Book Review; Page 1; Book Review Desk&lt;/P&gt;&lt;/SECTION&gt;
 * &lt;LENGTH&gt;&lt;P&gt;1206 words&lt;/P&gt;&lt;/LENGTH&gt;
 * &lt;HEADLINE&gt;&lt;P&gt;...&lt;/P&gt;&lt;/HEADLINE&gt;
 * &lt;BYLINE&gt;&lt;P&gt;By ..., Times Staff Writer&lt;/P&gt;&lt;/BYLINE&gt;
 * &lt;TEXT&gt;&lt;P&gt;...&lt;/P&gt;&lt;P&gt;...&lt;/P&gt;&lt;/TEXT&gt;
 * &lt;GRAPHIC&gt;&lt;P&gt;Photo, ... caption&lt;/P&gt;&lt;/GRAPHIC&gt;
 * &lt;TYPE&gt;&lt;P&gt;Column; Book Review&lt;/P&gt;&lt;/TYPE&gt;
 * &lt;/DOC&gt;
 * </pre>
 *
 * Note: DOCID is a running number, NOT the identifier used by the qrels - always use DOCNO.
 */
public class LaTimesParser extends TrecParser {

    /** LA010189-0001: month, day, two-digit year. */
    private static final Pattern DOCNO_DATE = Pattern.compile("^LA(\\d{2})(\\d{2})(\\d{2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern BY_PREFIX = Pattern.compile("^By\\s+", Pattern.CASE_INSENSITIVE);

    @Override
    public Source source() {
        return Source.LATIMES;
    }

    @Override
    protected TrecDocument parseDocument(String block) {
        String docno = docno(block);

        String date = "";
        Matcher m = DOCNO_DATE.matcher(docno);
        if (m.find()) {
            date = isoDateTwoDigitYear(m.group(3), m.group(1), m.group(2));
        }

        String title = cleanElement(block, "HEADLINE");
        String byline = BY_PREFIX.matcher(cleanElement(block, "BYLINE")).replaceFirst("");
        String text = cleanElement(block, "TEXT");

        Map<String, String> extras = new HashMap<>();
        FinancialTimesParser.putIfPresent(extras, "section", cleanElement(block, "SECTION"));
        FinancialTimesParser.putIfPresent(extras, "graphic", cleanElement(block, "GRAPHIC"));
        FinancialTimesParser.putIfPresent(extras, "type", cleanElement(block, "TYPE"));
        FinancialTimesParser.putIfPresent(extras, "subject", cleanElement(block, "SUBJECT"));
        FinancialTimesParser.putIfPresent(extras, "dateline", cleanElement(block, "DATELINE"));

        return new TrecDocument(docno, Source.LATIMES, date, title, byline, text, extras);
    }
}
