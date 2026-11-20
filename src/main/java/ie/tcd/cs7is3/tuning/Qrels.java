package ie.tcd.cs7is3.tuning;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** TREC qrels: {@code topic iteration docno relevance}. A document is relevant when relevance > 0. */
public final class Qrels {

    private final Map<String, Set<String>> relevant = new HashMap<>();

    private Qrels() {
    }

    public static Qrels load(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new IOException("Qrels file not found: " + file.toAbsolutePath());
        }
        Qrels q = new Qrels();
        List<String> lines = Files.readAllLines(file, StandardCharsets.ISO_8859_1);
        for (String line : lines) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 4) continue;
            int rel;
            try {
                rel = Integer.parseInt(p[3]);
            } catch (NumberFormatException e) {
                continue;
            }
            Set<String> set = q.relevant.computeIfAbsent(p[0], k -> new HashSet<>());
            if (rel > 0) set.add(p[2]);
        }
        q.relevant.values().removeIf(Set::isEmpty);
        if (q.relevant.isEmpty()) {
            throw new IOException("No relevant judgements found in " + file.toAbsolutePath());
        }
        return q;
    }

    public Set<String> relevant(String topic) {
        return relevant.getOrDefault(topic, Set.of());
    }

    public boolean hasTopic(String topic) {
        return relevant.containsKey(topic);
    }

    public int topicCount() {
        return relevant.size();
    }

    public int totalRelevant() {
        return relevant.values().stream().mapToInt(Set::size).sum();
    }
}
