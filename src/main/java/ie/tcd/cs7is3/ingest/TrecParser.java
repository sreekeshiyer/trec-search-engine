package ie.tcd.cs7is3.ingest;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * Base class for the four collection parsers. A corpus file holds many {@code <DOC>} blocks; the base
 * class splits the file and each subclass turns one block into a {@link TrecDocument}.
 */
public abstract class TrecParser {

    public abstract Source source();

    /** Parses one {@code <DOC>} block (content between {@code <DOC>} and {@code </DOC>}). */
    protected abstract TrecDocument parseDocument(String docBlock);

    /** Parses every document in a file's content. Blocks without a DOCNO are skipped. */
    public List<TrecDocument> parse(String fileContent) {
        List<TrecDocument> docs = new ArrayList<>();
        for (String block : Sgml.splitDocuments(fileContent)) {
            if (docno(block).isEmpty()) continue;
            docs.add(parseDocument(block));
        }
        return docs;
    }

    public List<TrecDocument> parseFile(Path file) throws IOException {
        return parse(readFile(file));
    }

    /**
     * Reads a corpus file. The collection is plain ASCII/Latin-1, so ISO-8859-1 is used: it never fails
     * on unexpected bytes, unlike UTF-8. Files ending in .gz are decompressed on the fly.
     */
    public static String readFile(Path file) throws IOException {
        if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gz")) {
            try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
                return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            }
        }
        return Files.readString(file, StandardCharsets.ISO_8859_1);
    }

    // ------------------------------------------------------------------ helpers for subclasses

    /** The DOCNO exactly as written, only surrounding whitespace removed. */
    protected static String docno(String block) {
        return Sgml.element(block, "DOCNO").trim();
    }

    protected static String cleanElement(String block, String tag) {
        return Sgml.clean(Sgml.element(block, tag));
    }

    /** Cleans all elements with this tag and joins them with a space (e.g. several DOCTITLEs). */
    protected static String cleanElements(String block, String tag) {
        StringBuilder sb = new StringBuilder();
        for (String raw : Sgml.elements(block, tag)) {
            String c = Sgml.clean(raw);
            if (c.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(c);
        }
        return sb.toString();
    }

    /** Parses a date with the given pattern; returns ISO yyyy-MM-dd or "" if it does not parse. */
    protected static String isoDate(String value, String pattern) {
        if (value == null || value.isBlank()) return "";
        try {
            return LocalDate.parse(value.trim(), DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH)).toString();
        } catch (DateTimeParseException e) {
            return "";
        }
    }

    /** "yyMMdd" style dates from the 1980s/90s (e.g. 910514 or LA's MMddyy) need an explicit century. */
    protected static String isoDateTwoDigitYear(String yy, String mm, String dd) {
        try {
            int year = 1900 + Integer.parseInt(yy);
            return LocalDate.of(year, Integer.parseInt(mm), Integer.parseInt(dd)).toString();
        } catch (RuntimeException e) {
            return "";
        }
    }
}
