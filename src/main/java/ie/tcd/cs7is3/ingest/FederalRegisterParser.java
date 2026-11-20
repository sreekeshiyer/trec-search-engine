package ie.tcd.cs7is3.ingest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Federal Register 1994 (folders fr94/01 ... fr94/12).
 *
 * <p>The messiest collection: the text is full of {@code <!-- PJG ... -->} typesetting comments and
 * SGML entities ({@code &hyph; &sect; &blank;}), and most structure is inside {@code <TEXT>}:
 *
 * <pre>
 * &lt;DOC&gt;
 * &lt;DOCNO&gt; FR940104-0-00001 &lt;/DOCNO&gt;
 * &lt;PARENT&gt; FR940104-0-00001 &lt;/PARENT&gt;
 * &lt;TEXT&gt;
 * &lt;!-- PJG FTAG 4700 --&gt;
 * &lt;USDEPT&gt;DEPARTMENT OF AGRICULTURE&lt;/USDEPT&gt;
 * &lt;AGENCY&gt;...&lt;/AGENCY&gt;  &lt;ACTION&gt;...&lt;/ACTION&gt;  &lt;SUMMARY&gt;...&lt;/SUMMARY&gt;
 * &lt;DOCTITLE&gt;...&lt;/DOCTITLE&gt;
 * ... body ...
 * &lt;FRFILING&gt;[FR Doc. 94-38 Filed 1-3-94; 8:45 am]&lt;/FRFILING&gt;
 * &lt;BILLING&gt;BILLING CODE 3410-02-P&lt;/BILLING&gt;
 * &lt;/TEXT&gt;
 * &lt;/DOC&gt;
 * </pre>
 *
 * The title is in {@code <DOCTITLE>} for some documents but, for most, only in the untagged
 * {@code <!-- PJG ITAG l=56 -->} block (see {@code ITAG_TITLE}).
 *
 * <p>The date is not a separate field, but it is encoded in the DOCNO (FR940104 = 4 Jan 1994).
 *
 * <p>Long notices are split into several consecutive DOCs and only the first part carries the title;
 * in 1994 data about 42,800 of the 55,630 DOCs are such continuation parts, and each issue section
 * starts with an untitled cover page ("Federal Register / Vol. 59, No. 2 / ..."). The {@code <PARENT>}
 * field does not identify the first part reliably (it often points to the cover page or to an unrelated
 * notice), so file order is used instead: an untitled part gets the title of the nearest earlier titled
 * DOC of the same issue section in the extra {@code partOf}. The {@code title} field itself is left empty,
 * so the indexer decides whether to use it.
 */
public class FederalRegisterParser extends TrecParser {

    private static final Pattern DOCNO_DATE = Pattern.compile("^FR(\\d{2})(\\d{2})(\\d{2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_CANONICAL_DOCNO =
            Pattern.compile("^(FR\\d{6}):(\\d+)-\\s*(\\d+)$", Pattern.CASE_INSENSITIVE);

    /** Administrative boilerplate (filing stamps, billing codes, CFR/docket numbers) that is not about the topic. */
    private static final String[] BOILERPLATE = {"FRFILING", "BILLING", "CFRNO", "RINDOCK"};

    /**
     * Most FR94 documents have no {@code <DOCTITLE>}: the title is an untagged block marked only by the
     * typesetting comment {@code <!-- PJG ITAG l=56 ... -->}, ending at the next {@code <!-- PJG /ITAG -->}.
     */
    private static final Pattern ITAG_TITLE = Pattern.compile(
            "<!--\\s*PJG ITAG l=56\\b[^>]*-->(.*?)<!--\\s*PJG /ITAG\\s*-->", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /** Upper-case section labels that start almost every rule ("AGENCY:", "ACTION:", "SUMMARY:" ...). */
    private static final Pattern SECTION_LABELS = Pattern.compile(
            "\\b(AGENCY|ACTION|SUMMARY|DATES|EFFECTIVE DATE|ADDRESSES|FOR FURTHER INFORMATION CONTACT|SUPPLEMENTARY INFORMATION):");

    @Override
    public Source source() {
        return Source.FR94;
    }

    /** Issue section of a DOCNO: FR940104-0-00003 -> FR940104-0 (0 = rules, 1 = proposed rules, 2 = notices). */
    private static final Pattern SECTION = Pattern.compile("^(FR\\d{6}-\\d+)-", Pattern.CASE_INSENSITIVE);

    @Override
    public List<TrecDocument> parse(String fileContent) {
        List<TrecDocument> docs = super.parse(fileContent);
        List<TrecDocument> out = new ArrayList<>(docs.size());
        String section = null;
        String lastTitle = "";
        for (TrecDocument d : docs) {
            Matcher m = SECTION.matcher(d.docno());
            String sec = m.find() ? m.group(1) : d.docno();
            if (!sec.equals(section)) {
                section = sec;
                lastTitle = "";
            }
            if (!d.title().isEmpty()) {
                lastTitle = d.title();
            } else if (!lastTitle.isEmpty() && !d.text().isEmpty()) {
                Map<String, String> extras = new HashMap<>(d.extras());
                extras.put("partOf", lastTitle);
                d = new TrecDocument(d.docno(), d.source(), d.date(), d.title(), d.byline(), d.text(), extras);
            }
            out.add(d);
        }
        return out;
    }

    @Override
    protected TrecDocument parseDocument(String block) {
        String docno = canonicalDocno(docno(block));

        String date = "";
        Matcher m = DOCNO_DATE.matcher(docno);
        if (m.find()) {
            date = isoDateTwoDigitYear(m.group(1), m.group(2), m.group(3));
        }

        String title = cleanElements(block, "DOCTITLE");
        if (title.isEmpty()) {
            Matcher t = ITAG_TITLE.matcher(block);
            if (t.find()) title = Sgml.clean(t.group(1));
        }
        String rawText = Sgml.element(block, "TEXT");
        String text = stripLabels(Sgml.clean(Sgml.removeElements(rawText, BOILERPLATE)));

        Map<String, String> extras = new HashMap<>();
        FinancialTimesParser.putIfPresent(extras, "usdept", cleanElement(block, "USDEPT"));
        FinancialTimesParser.putIfPresent(extras, "agency", stripLabels(cleanElement(block, "AGENCY")));
        FinancialTimesParser.putIfPresent(extras, "action", stripLabels(cleanElement(block, "ACTION")));
        FinancialTimesParser.putIfPresent(extras, "summary", stripLabels(cleanElement(block, "SUMMARY")));

        return new TrecDocument(docno, Source.FR94, date, title, "", text, extras);
    }

    /**
     * Uses the hyphenated identifier form emitted by the run files and expected by the qrels
     * normalisation in the evaluation script.
     */
    static String canonicalDocno(String value) {
        Matcher matcher = NON_CANONICAL_DOCNO.matcher(value.trim());
        if (!matcher.matches()) {
            return value.trim();
        }
        return matcher.group(1).toUpperCase() + "-" + matcher.group(2) + "-" + matcher.group(3);
    }

    static String stripLabels(String s) {
        return Sgml.collapseWhitespace(SECTION_LABELS.matcher(s).replaceAll(" "));
    }
}
