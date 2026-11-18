package ie.tcd.cs7is3.ingest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Command-line checks for the parsers (Role 1). Run from the project folder:
 *
 * <pre>
 * java -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar ie.tcd.cs7is3.ingest.CorpusTool stats  data [out.md]
 * java -cp target/trec-search-engine-1.0.0-SNAPSHOT.jar ie.tcd.cs7is3.ingest.CorpusTool sample data FBIS 3
 * </pre>
 *
 * <ul>
 *   <li>{@code stats}: parses the whole corpus and prints per-collection statistics (documents, empty
 *       fields, document lengths, duplicate DOCNOs, comparison with the expected counts). The table is
 *       also written to a Markdown file for the paper.</li>
 *   <li>{@code sample}: prints the first N parsed documents of one collection, to check the cleaning by eye.</li>
 * </ul>
 */
public final class CorpusTool {

    private CorpusTool() {
    }

    public static void main(String[] args) throws IOException {
        System.setOut(new java.io.PrintStream(System.out, true, StandardCharsets.UTF_8));   // show § etc. correctly
        if (args.length < 2) {
            System.out.println("usage: stats <dataDir> [out.md]  |  sample <dataDir> <FT|FR94|FBIS|LATIMES> [n]");
            return;
        }
        Path dataDir = Path.of(args[1]);
        switch (args[0]) {
            case "stats" -> {
                String report = stats(dataDir, Runtime.getRuntime().availableProcessors());
                System.out.println(report);
                Path out = Path.of(args.length > 2 ? args[2] : "results/corpus_stats.md");
                if (out.getParent() != null) Files.createDirectories(out.getParent());
                Files.writeString(out, report, StandardCharsets.UTF_8);
                System.out.println("Saved to " + out);
            }
            case "sample" -> {
                Source source = Source.valueOf(args.length > 2 ? args[2].toUpperCase(Locale.ROOT) : "FT");
                int n = args.length > 3 ? Integer.parseInt(args[3]) : 3;
                sample(dataDir, source, n);
            }
            default -> System.out.println("unknown command: " + args[0]);
        }
    }

    // ------------------------------------------------------------------ stats

    /** Per-collection counters; lists of lengths are kept to compute medians. */
    static final class SourceStats {
        long files;
        long docs;
        long emptyText;
        long emptyTitle;
        long untitledParts;
        long untitledCovers;
        long untitledEmpty;
        long missingDate;
        long totalTokens;
        long maxTokens;
        final List<Integer> lengths = new ArrayList<>();

        synchronized void add(TrecDocument d) {
            docs++;
            if (d.text().isEmpty()) emptyText++;
            if (d.title().isEmpty()) emptyTitle++;
            if (d.title().isEmpty()) {
                if (!d.extra("partOf").isEmpty()) untitledParts++;
                else if (d.text().isEmpty()) untitledEmpty++;
                else if (d.text().startsWith("Federal Register /")) untitledCovers++;
            }
            if (d.date().isEmpty()) missingDate++;
            int tokens = countTokens(d.titleAndText());
            totalTokens += tokens;
            maxTokens = Math.max(maxTokens, tokens);
            lengths.add(tokens);
        }
    }

    public static String stats(Path dataDir, int threads) throws IOException {
        CorpusReader reader = new CorpusReader(dataDir);
        Map<Source, SourceStats> stats = new EnumMap<>(Source.class);
        for (Source s : Source.values()) stats.put(s, new SourceStats());
        for (CorpusReader.SourceFile f : reader.discoverFiles()) stats.get(f.source()).files++;

        Set<String> seen = ConcurrentHashMap.newKeySet();
        Set<String> duplicates = ConcurrentHashMap.newKeySet();

        long start = System.nanoTime();
        long total = reader.forEachDocumentParallel(doc -> {
            stats.get(doc.source()).add(doc);
            if (!seen.add(doc.docno())) duplicates.add(doc.docno());
        }, threads);
        double seconds = (System.nanoTime() - start) / 1e9;

        StringBuilder sb = new StringBuilder();
        sb.append("# Corpus statistics\n\n");
        sb.append(String.format(Locale.ROOT, "Parsed %,d documents in %.1f s (%d threads).%n%n", total, seconds, threads));
        sb.append("| Collection | Files | Documents | Expected | Empty text | No title | No date | Mean tokens | Median tokens | Max tokens | Total tokens |\n");
        sb.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        long allTokens = 0;
        for (Source s : Source.values()) {
            SourceStats st = stats.get(s);
            allTokens += st.totalTokens;
            sb.append(String.format(Locale.ROOT, "| %s | %,d | %,d | %,d%s | %,d | %,d | %,d | %.0f | %d | %,d | %,d |%n",
                    s.displayName(), st.files, st.docs, s.expectedDocs(), st.docs == s.expectedDocs() ? " (OK)" : " (MISMATCH)",
                    st.emptyText, st.emptyTitle, st.missingDate,
                    st.docs == 0 ? 0.0 : (double) st.totalTokens / st.docs, median(st.lengths), st.maxTokens,
                    st.totalTokens));
        }
        sb.append(String.format(Locale.ROOT, "| **Total** | | **%,d** | %,d | | | | %.0f | | | %,d |%n",
                total, 528_155, total == 0 ? 0.0 : (double) allTokens / total, allTokens));
        sb.append("\nTokens = whitespace-separated words in title + text, before any analyzer.\n");
        SourceStats fr = stats.get(Source.FR94);
        if (fr.untitledParts > 0) {
            sb.append(String.format(Locale.ROOT, "%nFederal Register \"No title\" (%,d): %,d continuation parts of a longer notice "
                    + "(notice title in the extra `partOf`), %,d issue cover pages, %,d DOCs with no text, "
                    + "%,d other DOCs with no earlier title in the same issue section.%n",
                    fr.emptyTitle, fr.untitledParts, fr.untitledCovers, fr.untitledEmpty,
                    fr.emptyTitle - fr.untitledParts - fr.untitledCovers - fr.untitledEmpty));
        }
        sb.append(duplicates.isEmpty()
                ? "\nDOCNO check: all DOCNOs are unique.\n"
                : "\nDOCNO check: " + duplicates.size() + " duplicate DOCNOs, e.g. " + duplicates.stream().limit(5).toList() + "\n");
        return sb.toString();
    }

    static int countTokens(String s) {
        int count = 0;
        boolean inToken = false;
        for (int i = 0; i < s.length(); i++) {
            boolean ws = Character.isWhitespace(s.charAt(i));
            if (!ws && !inToken) count++;
            inToken = !ws;
        }
        return count;
    }

    static int median(List<Integer> values) {
        if (values.isEmpty()) return 0;
        List<Integer> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }

    // ------------------------------------------------------------------ sample

    static void sample(Path dataDir, Source source, int n) throws IOException {
        int shown = 0;
        for (CorpusReader.SourceFile f : new CorpusReader(dataDir).discoverFiles()) {
            if (f.source() != source) continue;
            for (TrecDocument d : source.parser().parseFile(f.path())) {
                System.out.println("==================== " + d.docno() + "  (" + f.path().getFileName() + ")");
                System.out.println("date   : " + d.date());
                System.out.println("title  : " + d.title());
                System.out.println("byline : " + d.byline());
                System.out.println("extras : " + d.extras());
                String text = d.text();
                System.out.println("text   : " + (text.length() > 600 ? text.substring(0, 600) + " ..." : text));
                if (++shown >= n) return;
            }
        }
        if (shown == 0) System.out.println("No " + source + " documents found under " + dataDir);
    }
}
