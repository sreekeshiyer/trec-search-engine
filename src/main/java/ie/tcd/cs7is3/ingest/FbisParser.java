package ie.tcd.cs7is3.ingest;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Foreign Broadcast Information Service 1996 (folder fbis, files fb396001 ... fb496xxx).
 *
 * <pre>
 * &lt;DOC&gt;
 * &lt;DOCNO&gt; FBIS3-1 &lt;/DOCNO&gt;
 * &lt;HT&gt;  "cr00000011094001" &lt;/HT&gt;
 * &lt;HEADER&gt;
 * &lt;H2&gt;   March Reports &lt;/H2&gt;
 * &lt;DATE1&gt;  1 March 1994 &lt;/DATE1&gt;
 * Article Type:FBIS
 * Document Type:FOREIGN BROADCAST INFORMATION SERVICE
 * &lt;H3&gt; &lt;TI&gt;   Title of the report &lt;/TI&gt;&lt;/H3&gt;
 * &lt;/HEADER&gt;
 * &lt;TEXT&gt;
 * Language: &lt;F P=105&gt; Russian &lt;/F&gt;
 * Article Type:BFN
 * &lt;F P=106&gt; [Report by ...] &lt;/F&gt;
 * [Text] ...
 * &lt;/TEXT&gt;
 * &lt;/DOC&gt;
 * </pre>
 *
 * The {@code <F P=...>} tags are never closed consistently, so they are simply stripped. The
 * "Language:", "Article Type:" lines and markers such as "[Text]" appear in almost every document,
 * so they are removed from the body.
 */
public class FbisParser extends TrecParser {

    /** Header lines inside TEXT such as "Language: <F P=105> Russian </F>" and "Article Type:BFN". */
    private static final Pattern HEADER_LINES = Pattern.compile("^\\s*(Language|Article Type|Document Type):.*$",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
    private static final Pattern MARKERS = Pattern.compile("\\[(Text|Excerpt|Excerpts|Passage omitted|Words indistinct|Article)\\]",
            Pattern.CASE_INSENSITIVE);

    /** Function words a cut-off title can end with ("... OPINION POLLS ON"). */
    private static final Pattern DANGLING_END = Pattern.compile(
            "\\b(ON|OF|AND|OR|TO|FOR|IN|THE|A|AN|WITH|AT|BY|FROM|OVER|AGAINST|ABOUT|AFTER|AS)$", Pattern.CASE_INSENSITIVE);

    private static final Pattern LANGUAGE = Pattern.compile("<F P=105>\\s*([^<]+)", Pattern.CASE_INSENSITIVE);

    @Override
    public Source source() {
        return Source.FBIS;
    }

    @Override
    protected TrecDocument parseDocument(String block) {
        String docno = docno(block);

        String rawDate = cleanElement(block, "DATE1");      // e.g. "1 March 1994"
        String date = isoDate(rawDate, "d MMMM yyyy");
        if (date.isEmpty()) date = isoDate(rawDate, "d MMM yyyy");

        String title = cleanElement(block, "TI");

        String rawText = HEADER_LINES.matcher(Sgml.element(block, "TEXT")).replaceAll(" ");
        title = joinSplitTitle(title, rawText);
        String text = Sgml.clean(rawText);
        text = Sgml.collapseWhitespace(MARKERS.matcher(text).replaceAll(" "));

        Map<String, String> extras = new HashMap<>();
        FinancialTimesParser.putIfPresent(extras, "language", language(block));
        FinancialTimesParser.putIfPresent(extras, "region", cleanElement(block, "H2"));

        return new TrecDocument(docno, Source.FBIS, date, title, "", text, extras);
    }

    /**
     * Long FBIS titles are cut at the end of the {@code <TI>} line and continue as the first line of
     * {@code <TEXT>} (e.g. "...OPINION POLLS ON" + "POLITICIANS, PARTY PREFERENCES"). The first text line is
     * added to the title only when the title ends with a function word, so it is clearly unfinished; a
     * complete all-caps title followed by a heading such as "INTRODUCTION" is left alone. The line also
     * stays in the text.
     */
    static String joinSplitTitle(String title, String rawText) {
        if (title.isEmpty()) return title;
        String firstLine = "";
        for (String line : rawText.split("\\R")) {
            String c = Sgml.clean(line);
            if (!c.isEmpty()) {
                firstLine = c;
                break;
            }
        }
        if (firstLine.isEmpty() || firstLine.length() > 150 || !isAllCaps(firstLine)) return title;
        return DANGLING_END.matcher(title).find() ? title + " " + firstLine : title;
    }

    private static boolean isAllCaps(String s) {
        boolean hasLetter = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isLowerCase(ch)) return false;
            if (Character.isLetter(ch)) hasLetter = true;
        }
        return hasLetter;
    }

    /** The original language is in an {@code <F P=105>} field. */
    private static String language(String block) {
        Matcher m = LANGUAGE.matcher(block);
        return m.find() ? Sgml.collapseWhitespace(m.group(1)) : "";
    }
}
