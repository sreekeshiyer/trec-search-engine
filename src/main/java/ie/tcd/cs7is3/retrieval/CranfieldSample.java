package ie.tcd.cs7is3.retrieval;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

/**
 * Turns the Cranfield collection into the same shape the Part 2 pipeline will produce,
 * so the retrieval and evaluation code can be tested before the real collection is ready:
 *
 *   out/index        Lucene index with fields  docno (stored id), title, content
 *   out/queries.tsv  queryId TAB query text   (ids 1..225 = position in cran.qry)
 *   out/qrels.txt    TREC qrels               (queryId 0 docno relevance)
 *
 * In Part 2, "title" corresponds to the article headline and "content" to the body text.
 */
public final class CranfieldSample {

    private record Doc(String id, String title, String text) {}

    private CranfieldSample() {}

    public static void prepare(Path cranDir, Path outDir, Analyzer analyzer) throws IOException {
        Files.createDirectories(outDir);

        List<Doc> docs = readDocuments(cranDir.resolve("cran.all.1400"));
        List<String> queries = readQueries(cranDir.resolve("cran.qry"));

        buildIndex(docs, outDir.resolve("index"), analyzer);
        writeQueries(queries, outDir.resolve("queries.tsv"));
        writeQrels(cranDir.resolve("cranqrel"), outDir.resolve("qrels.txt"));

        System.out.println("Indexed " + docs.size() + " documents, wrote " + queries.size()
                + " queries and the qrels to " + outDir);
    }

    /** Splits cran.all.1400 on its .I / .T / .A / .B / .W markers. Only title and text are kept. */
    private static List<Doc> readDocuments(Path file) throws IOException {
        List<Doc> docs = new ArrayList<>();
        String id = null;
        String section = "";
        StringBuilder title = new StringBuilder();
        StringBuilder text = new StringBuilder();

        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.startsWith(".I")) {
                if (id != null) {
                    docs.add(new Doc(id, title.toString().trim(), text.toString().trim()));
                }
                id = line.substring(2).trim();
                title.setLength(0);
                text.setLength(0);
                section = "";
            } else if (line.equals(".T") || line.equals(".A") || line.equals(".B") || line.equals(".W")) {
                section = line;
            } else if (section.equals(".T")) {
                title.append(line).append(' ');
            } else if (section.equals(".W")) {
                text.append(line).append(' ');
            }
        }
        if (id != null) {
            docs.add(new Doc(id, title.toString().trim(), text.toString().trim()));
        }
        return docs;
    }

    /** Returns the query texts in file order. Position (1-based) is the id cranqrel uses. */
    private static List<String> readQueries(Path file) throws IOException {
        List<String> queries = new ArrayList<>();
        StringBuilder text = null;

        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.startsWith(".I")) {
                if (text != null) {
                    queries.add(text.toString().trim());
                }
                text = new StringBuilder();
            } else if (!line.equals(".W") && text != null) {
                text.append(line).append(' ');
            }
        }
        if (text != null) {
            queries.add(text.toString().trim());
        }
        return queries;
    }

    private static void buildIndex(List<Doc> docs, Path indexDir, Analyzer analyzer) throws IOException {
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);

        try (Directory dir = FSDirectory.open(indexDir);
             IndexWriter writer = new IndexWriter(dir, config)) {
            for (Doc d : docs) {
                Document doc = new Document();
                doc.add(new StringField("docno", d.id(), Field.Store.YES));
                doc.add(new TextField("title", d.title(), Field.Store.NO));
                doc.add(new TextField("content", d.text(), Field.Store.NO));
                writer.addDocument(doc);
            }
        }
    }

    private static void writeQueries(List<String> queries, Path out) throws IOException {
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
            for (int i = 0; i < queries.size(); i++) {
                pw.println((i + 1) + "\t" + queries.get(i));
            }
        }
    }

    /** cranqrel is "query doc grade"; trec_eval needs "query 0 doc grade". */
    private static void writeQrels(Path cranqrel, Path out) throws IOException {
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
            for (String line : Files.readAllLines(cranqrel, StandardCharsets.UTF_8)) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length >= 3) {
                    pw.println(parts[0] + " 0 " + parts[1] + " " + parts[2]);
                }
            }
        }
    }
}
