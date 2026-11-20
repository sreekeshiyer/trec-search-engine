package ie.tcd.cs7is3.ingest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Entry point for the rest of the system: finds every corpus file under the data folder, picks the
 * right parser and hands each parsed {@link TrecDocument} to a consumer.
 *
 * <p>Expected layout (the unzipped "Assignment Two" folder), though any nesting works because the
 * source is taken from the nearest folder named ft / fr94 / fbis / latimes:
 *
 * <pre>
 * data/ ft/ft911/ft911_1 ...   fr94/01/fr940104.0 ...   fbis/fb396001 ...   latimes/la010189 ...   dtds/
 * </pre>
 *
 * README/readchg files, DTDs and archives are skipped.
 *
 * <p>Typical use (Role 2's indexer):
 *
 * <pre>{@code
 * CorpusReader reader = new CorpusReader(Path.of("data"));
 * reader.forEachDocumentParallel(doc -> writer.addDocument(toLuceneDoc(doc)), 8);
 * }</pre>
 */
public class CorpusReader {

    /** A corpus file and the collection it belongs to. */
    public record SourceFile(Path path, Source source) {
    }

    private final Path dataDir;

    public CorpusReader(Path dataDir) {
        this.dataDir = dataDir;
    }

    /** All corpus files, sorted by path so runs are reproducible. */
    public List<SourceFile> discoverFiles() throws IOException {
        if (!Files.isDirectory(dataDir)) {
            throw new IOException("Data folder not found: " + dataDir.toAbsolutePath());
        }
        List<SourceFile> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dataDir)) {
            for (Path p : (Iterable<Path>) walk.filter(Files::isRegularFile).sorted(Comparator.naturalOrder())::iterator) {
                if (isSkipped(p)) continue;
                Optional<Source> source = sourceFromPath(p);
                if (source.isEmpty()) source = sourceFromContent(p);
                source.ifPresent(s -> files.add(new SourceFile(p, s)));
            }
        }
        if (files.isEmpty()) {
            throw new IOException("No TREC corpus files (ft/, fr94/, fbis/, latimes/) found under "
                    + dataDir.toAbsolutePath());
        }
        return files;
    }

    /** Parses every document one file after another. Returns the number of documents. */
    public long forEachDocument(Consumer<TrecDocument> consumer) throws IOException {
        long count = 0;
        for (SourceFile f : discoverFiles()) {
            for (TrecDocument doc : f.source().parser().parseFile(f.path())) {
                consumer.accept(doc);
                count++;
            }
        }
        return count;
    }

    /**
     * Same as {@link #forEachDocument} but parses files on several threads. The consumer is called from
     * several threads at once, so it must be thread-safe ({@code IndexWriter.addDocument} is).
     */
    public long forEachDocumentParallel(Consumer<TrecDocument> consumer, int threads) throws IOException {
        List<SourceFile> files = discoverFiles();
        AtomicLong count = new AtomicLong();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, threads));
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (SourceFile f : files) {
                futures.add(pool.submit(() -> {
                    try {
                        for (TrecDocument doc : f.source().parser().parseFile(f.path())) {
                            consumer.accept(doc);
                            count.incrementAndGet();
                        }
                    } catch (IOException e) {
                        throw new UncheckedIOException("Failed to read " + f.path(), e);
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while reading the corpus", e);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof UncheckedIOException uio) throw uio.getCause();
            if (cause instanceof RuntimeException re) throw re;
            throw new IOException(cause);
        } finally {
            pool.shutdownNow();
        }
        return count.get();
    }

    /** Not corpus files: READMEs (readmeft, readchg.txt...), DTDs, archives, hidden files. */
    static boolean isSkipped(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.startsWith(".") || name.startsWith("read")) return true;
        if (name.endsWith(".dtd") || name.endsWith(".zip") || name.endsWith(".tar") || name.endsWith(".md")
                || name.endsWith(".pdf") || name.endsWith(".z")) return true;
        for (Path part : file) {
            if (part.toString().equalsIgnoreCase("dtds")) return true;
        }
        return false;
    }

    /** The nearest parent folder named ft / fr94 / fbis / latimes decides the collection. */
    static Optional<Source> sourceFromPath(Path file) {
        for (Path dir = file.getParent(); dir != null; dir = dir.getParent()) {
            Path name = dir.getFileName();
            if (name == null) break;
            Optional<Source> s = Source.fromDirectoryName(name.toString());
            if (s.isPresent()) return s;
        }
        return Optional.empty();
    }

    /** Fallback for unexpected layouts: look at the first DOCNO in the file. */
    static Optional<Source> sourceFromContent(Path file) {
        try {
            String content = TrecParser.readFile(file);
            List<String> docs = Sgml.splitDocuments(content);
            if (docs.isEmpty()) return Optional.empty();
            return Source.fromDocno(Sgml.element(docs.get(0), "DOCNO"));
        } catch (IOException e) {
            return Optional.empty();
        }
    }
}
