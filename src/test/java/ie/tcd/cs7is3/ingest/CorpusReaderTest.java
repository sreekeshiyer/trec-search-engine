package ie.tcd.cs7is3.ingest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;

/** Checks file discovery, skipping of non-corpus files, parallel reading and .gz support. */
class CorpusReaderTest {

    private static final Set<String> ALL_DOCNOS = new TreeSet<>(List.of(
            "FT911-1", "FT911-2", "FR940104-0-00001", "FR940104-0-00002", "FR940104-0-00003", "FR940104-0-00004", "FR940104-2-00001",
            "FBIS3-1", "FBIS3-2", "FBIS3-3", "FBIS3-4", "LA010189-0001", "LA010189-0002"));

    private final Path corpus = ParsersTest.fixture("");

    @Test
    void findsOnlyCorpusFiles() throws Exception {
        List<CorpusReader.SourceFile> files = new CorpusReader(corpus).discoverFiles();
        // readmeft, readchg.txt and dtds/ftdtd are skipped
        assertEquals(4, files.size());
        List<Source> sources = new ArrayList<>();
        for (CorpusReader.SourceFile f : files) sources.add(f.source());
        Collections.sort(sources);
        assertEquals(List.of(Source.FT, Source.FR94, Source.FBIS, Source.LATIMES), sources);
    }

    @Test
    void readsEveryDocumentOnce() throws Exception {
        Set<String> sequential = new TreeSet<>();
        long n = new CorpusReader(corpus).forEachDocument(d -> sequential.add(d.docno()));
        assertEquals(13, n);
        assertEquals(ALL_DOCNOS, sequential);

        Set<String> parallel = ConcurrentHashMap.newKeySet();
        long n2 = new CorpusReader(corpus).forEachDocumentParallel(d -> parallel.add(d.docno()), 4);
        assertEquals(13, n2);
        assertEquals(ALL_DOCNOS, new TreeSet<>(parallel));
    }

    @Test
    void readsGzipFilesAndUnusualLayouts() throws Exception {
        Path tmp = Files.createTempDirectory("corpus-test");
        // a gzipped FT file in the normal place
        Path gz = tmp.resolve("ft/ft911/ft911_1.gz");
        Files.createDirectories(gz.getParent());
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(gz))) {
            out.write(Files.readAllBytes(ParsersTest.fixture("ft/ft911/ft911_1")));
        }
        // an FBIS file in a folder with an unexpected name: detected from its DOCNO
        Path odd = tmp.resolve("misc/somefile");
        Files.createDirectories(odd.getParent());
        Files.copy(ParsersTest.fixture("fbis/fb396001"), odd);

        List<String> docnos = new ArrayList<>();
        new CorpusReader(tmp).forEachDocument(d -> docnos.add(d.source() + ":" + d.docno()));
        Collections.sort(docnos);
        assertEquals(List.of("FBIS:FBIS3-1", "FBIS:FBIS3-2", "FBIS:FBIS3-3", "FBIS:FBIS3-4", "FT:FT911-1", "FT:FT911-2"), docnos);
    }

    @Test
    void statsReport() throws Exception {
        String report = CorpusTool.stats(corpus, 2);
        assertTrue(report.contains("Parsed 13 documents"), report);
        assertTrue(report.contains("| Financial Times | 1 | 2 |"), report);
        assertTrue(report.contains("all DOCNOs are unique"), report);
        assertTrue(report.contains("Federal Register \"No title\" (3): 1 continuation parts of a longer notice"), report);
        assertTrue(report.contains("1 issue cover pages, 1 DOCs with no text, 0 other"), report);
    }

    @Test
    void missingOrEmptyCorpusIsAnError() throws Exception {
        Path empty = Files.createTempDirectory("empty-corpus");
        assertThrows(IOException.class, () -> new CorpusReader(empty).discoverFiles());
        assertThrows(IOException.class, () -> new CorpusReader(empty.resolve("missing")).discoverFiles());
    }
}
