package ie.tcd.cs7is3.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Checks each collection parser against small fixture files written in the real TREC SGML formats. */
class ParsersTest {

    static Path fixture(String relative) {
        try {
            return Path.of(ParsersTest.class.getResource("/fixtures/corpus/" + relative).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void financialTimes() throws Exception {
        List<TrecDocument> docs = new FinancialTimesParser().parseFile(fixture("ft/ft911/ft911_1"));
        assertEquals(2, docs.size());

        TrecDocument d = docs.get(0);
        assertEquals("FT911-1", d.docno());
        assertEquals(Source.FT, d.source());
        assertEquals("1991-05-14", d.date());
        // the "FT  14 MAY 91 / " prefix is removed and the two headline lines are joined
        assertEquals("International Company News: Contigas plans DM900m east German project", d.title());
        assertEquals("DAVID GOODHART", d.byline());
        assertTrue(d.text().startsWith("CONTIGAS, the German gas group"));
        assertTrue(d.text().endsWith("of Thuringia."));
        assertEquals("BONN", d.extra("dateline"));

        TrecDocument d2 = docs.get(1);
        assertEquals("(CORRECTED) Jubilee of a jet that did what it was designed to do", d2.title());
        assertEquals("Profits & losses: the Comet's first flight was 40 years ago <today>.", d2.text());
        assertEquals("", d2.byline());
    }

    @Test
    void federalRegister() throws Exception {
        List<TrecDocument> docs = new FederalRegisterParser().parseFile(fixture("fr94/01/fr940104.0"));
        assertEquals(5, docs.size());

        TrecDocument d = docs.get(0);
        assertEquals("FR940104-0-00001", d.docno());          // spaces around the DOCNO are trimmed
        assertEquals("1994-01-04", d.date());                  // taken from the DOCNO
        assertEquals("Olives Grown in California; Change in Reporting Requirements", d.title());

        String text = d.text();
        assertFalse(text.contains("PJG"), "typesetting comments removed");
        assertFalse(text.contains("<"), "no tags left");
        assertFalse(text.contains("&"), "entities decoded");
        assertTrue(text.contains("inventories-on-hand"));
        assertTrue(text.contains("§932.152"));
        assertTrue(text.contains("order program"));            // &blank; becomes a space
        assertFalse(text.contains("BILLING CODE"), "billing boilerplate removed");
        assertFalse(text.contains("FR Doc"), "filing stamp removed");
        assertFalse(text.contains("7 CFR Part 932"), "CFR number removed");
        assertEquals("Agricultural Marketing Service, USDA.", d.extra("agency"));
        assertFalse(text.contains("SUMMARY:"), "section labels removed");
        assertTrue(text.contains("This final rule changes the date"));

        TrecDocument empty = docs.get(1);
        assertEquals("FR940104-0-00002", empty.docno());
        assertEquals("", empty.text());                       // only comments inside TEXT

        // real FR94 layout: no <DOCTITLE>, the title is the untagged "PJG ITAG l=56" block
        TrecDocument noDoctitle = docs.get(2);
        assertEquals("Navel and Valencia Oranges Grown in Arizona and Designated Parts of California; "
                + "Change in Reporting Requirements", noDoctitle.title());
        assertTrue(noDoctitle.text().endsWith("handling of navel and Valencia oranges."));
        assertEquals("", noDoctitle.extra("partOf"));

        // continuation part: title stays empty, the notice title is carried over in "partOf"
        TrecDocument part = docs.get(3);
        assertEquals("", part.title());
        assertEquals(noDoctitle.title(), part.extra("partOf"));
        assertEquals("", empty.extra("partOf"));               // empty DOCs get nothing

        // a new issue section (-2- = notices) starts with an untitled cover page: no carry-over
        TrecDocument cover = docs.get(4);
        assertEquals("FR940104-2-00001", cover.docno());
        assertEquals("", cover.extra("partOf"));
    }

    @Test
    void fbis() throws Exception {
        List<TrecDocument> docs = new FbisParser().parseFile(fixture("fbis/fb396001"));
        assertEquals(4, docs.size());

        TrecDocument d = docs.get(0);
        assertEquals("FBIS3-1", d.docno());
        assertEquals("1994-03-01", d.date());
        assertEquals("FORMER YUGOSLAV REPUBLIC OF MACEDONIA: OPINION POLLS ON INSTITUTIONS, LEADERS", d.title());
        assertEquals("Macedonian", d.extra("language"));
        assertEquals("March Reports", d.extra("region"));

        String text = d.text();
        assertFalse(text.contains("Language:"));
        assertFalse(text.contains("Article Type"));
        assertFalse(text.contains("[Text]"));
        assertFalse(text.contains("<F"));
        assertTrue(text.startsWith("[Article by Apostolski: \"Bulgarians in Disfavor\"] Skopje, 28 Feb (MIC)"));
        assertTrue(text.endsWith("trust the army & the church most."));

        TrecDocument d2 = docs.get(1);
        assertEquals("1994-03-02", d2.date());
        assertEquals("Moscow, 1 Mar -- Deputies debated the 1994 budget.", d2.text());
        assertEquals("Russian Parliament Debates Budget", d2.title());   // normal title left alone

        // real FBIS3-1 layout: the title is cut after "ON" and continues as the first line of TEXT
        TrecDocument split = docs.get(2);
        assertEquals("FORMER YUGOSLAV REPUBLIC OF MACEDONIA: OPINION POLLS ON POLITICIANS, PARTY PREFERENCES",
                split.title());
        assertFalse(split.text().contains("FOREIGN MEDIA NOTE"));

        // a complete all-caps title followed by a section heading is NOT joined
        assertEquals("FBIS MEDIA GUIDE: THE FORMER YUGOSLAVIA", docs.get(3).title());
        assertTrue(docs.get(3).text().startsWith("INTRODUCTION This guide"));
    }

    @Test
    void laTimes() throws Exception {
        List<TrecDocument> docs = new LaTimesParser().parseFile(fixture("latimes/la010189"));
        assertEquals(2, docs.size());

        TrecDocument d = docs.get(0);
        assertEquals("LA010189-0001", d.docno());            // DOCNO, not DOCID
        assertEquals("1989-01-01", d.date());
        assertEquals("LOOKING BACK AT THE HOLOCAUST: WHY THE NAZIS ROSE", d.title());
        assertEquals("RICHARD EDER, Times Book Critic", d.byline());
        assertEquals("The book's first chapter describes Germany's economy in 1923. A second paragraph follows here.",
                d.text());
        assertEquals("Book Review; Page 1; Book Review Desk", d.extra("section"));
        assertEquals("Photo, Author at home in 1988.", d.extra("graphic"));

        TrecDocument photoOnly = docs.get(1);
        assertEquals("", photoOnly.text());
        assertEquals("Photo only, no article text.", photoOnly.extra("graphic"));
    }

    @Test
    void sgmlHelpers() {
        assertEquals("a b", Sgml.clean("<!-- PJG x -->a<P>\n\n b</P>"));
        assertEquals("A & B", Sgml.clean("&#65; &amp; &#x42;"));
        assertEquals("x y", Sgml.clean("x&unknownentity;y"));
        assertEquals(2, Sgml.splitDocuments("<DOC>1</DOC> junk <doc>2</doc>").size());
        assertEquals("inner", Sgml.element("<TI>inner</TI>", "ti"));
        assertEquals("keep", Sgml.clean(Sgml.removeElements("<BILLING>x</BILLING>keep", "BILLING")));
    }

    @Test
    void sourceFromDocno() {
        assertEquals(Source.FT, Source.fromDocno("FT911-1").orElseThrow());
        assertEquals(Source.FR94, Source.fromDocno(" FR940104-0-00001 ").orElseThrow());
        assertEquals(Source.FBIS, Source.fromDocno("FBIS4-10000").orElseThrow());
        assertEquals(Source.LATIMES, Source.fromDocno("LA123190-0134").orElseThrow());
        assertTrue(Source.fromDocno("XYZ-1").isEmpty());
    }
}
