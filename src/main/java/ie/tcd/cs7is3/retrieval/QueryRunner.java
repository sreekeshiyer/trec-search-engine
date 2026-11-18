package ie.tcd.cs7is3.retrieval;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.StoredFields;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;

/**
 * Runs every query against the index and writes a TREC run file:
 *
 *     queryId Q0 docno rank score runTag
 *
 * Inputs are deliberately simple so the other roles can plug in later:
 *   - the index must have a stored "docno" field (Role 1 / Role 2)
 *   - queries come from a TSV file: queryId TAB query text (Role 3)
 */
public final class QueryRunner {

    /** One query: its id exactly as the qrels file uses it, and its text. */
    public record QueryEntry(String id, String text) {}

    private QueryRunner() {}

    /** Reads "queryId TAB text" lines. Blank lines and lines starting with # are skipped. */
    public static List<QueryEntry> readQueries(Path tsv) throws IOException {
        List<QueryEntry> queries = new ArrayList<>();
        for (String line : Files.readAllLines(tsv, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            int tab = line.indexOf('\t');
            if (tab < 0) {
                throw new IOException("Query line has no TAB between id and text: " + line);
            }
            queries.add(new QueryEntry(line.substring(0, tab).trim(), line.substring(tab + 1).trim()));
        }
        return queries;
    }

    /**
     * Parses a field list such as "title^2,content" into field name -> boost.
     * A field without ^ gets boost 1.0. Order is kept.
     */
    public static Map<String, Float> parseFields(String spec) {
        Map<String, Float> fields = new LinkedHashMap<>();
        for (String part : spec.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            int caret = p.indexOf('^');
            if (caret < 0) {
                fields.put(p, 1.0f);
            } else {
                fields.put(p.substring(0, caret), Float.parseFloat(p.substring(caret + 1)));
            }
        }
        if (fields.isEmpty()) {
            throw new IllegalArgumentException("No fields given in '" + spec + "'");
        }
        return fields;
    }

    /**
     * Searches every query and writes the run file.
     *
     * @param searcher an IndexSearcher that already has the retrieval model set
     * @param analyzer must be the same analyzer that built the index
     * @param fields   field name -> boost, e.g. {title=2.0, content=1.0}
     * @param topN     results per query (Part 2 asks for 1000)
     * @return how many queries produced results
     */
    public static int run(IndexSearcher searcher, Analyzer analyzer, Map<String, Float> fields,
                          List<QueryEntry> queries, int topN, String runTag, Path runFile)
            throws IOException {

        String[] fieldNames = fields.keySet().toArray(new String[0]);
        MultiFieldQueryParser parser = new MultiFieldQueryParser(fieldNames, analyzer, fields);
        StoredFields stored = searcher.storedFields();
        int answered = 0;

        Path parent = runFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (BufferedWriter bw = Files.newBufferedWriter(runFile, StandardCharsets.UTF_8);
             PrintWriter out = new PrintWriter(bw)) {

            for (QueryEntry q : queries) {
                Query query = parseOrNull(parser, q);
                if (query == null) {
                    continue;
                }
                ScoreDoc[] hits = searcher.search(query, topN).scoreDocs;
                for (int i = 0; i < hits.length; i++) {
                    Document doc = stored.document(hits[i].doc);
                    String docno = doc.get("docno");
                    if (docno == null) {
                        throw new IOException("Index document has no stored 'docno' field");
                    }
                    out.println(q.id() + " Q0 " + docno + " " + (i + 1) + " " + hits[i].score + " " + runTag);
                }
                if (hits.length > 0) {
                    answered++;
                }
            }
        }
        return answered;
    }

    /** Escapes Lucene query syntax characters, then parses. Returns null if nothing is left to search. */
    private static Query parseOrNull(MultiFieldQueryParser parser, QueryEntry q) {
        String text = QueryParser.escape(q.text());
        if (text.isBlank()) {
            System.err.println("Warning: query " + q.id() + " is empty, skipped");
            return null;
        }
        try {
            return parser.parse(text);
        } catch (ParseException e) {
            System.err.println("Warning: query " + q.id() + " could not be parsed, skipped: " + e.getMessage());
            return null;
        }
    }
}
