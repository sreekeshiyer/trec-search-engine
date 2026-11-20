package ie.tcd.cs7is3.tuning;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * trec_eval-compatible MAP, P@5, P@10 and recall@1000, averaged over the topics that have relevant documents
 * in the qrels (a topic with no results scores 0).
 */
public record Metrics(double map, double p5, double p10, double recall1000, Map<String, Double> apPerTopic) {

    public static Metrics of(Map<String, List<String>> rankings, Qrels qrels, Iterable<String> topics) {
        double sumAp = 0, sumP5 = 0, sumP10 = 0, sumR = 0;
        int n = 0;
        Map<String, Double> ap = new TreeMap<>();
        for (String topic : topics) {
            if (!qrels.hasTopic(topic)) continue;
            Set<String> rel = qrels.relevant(topic);
            List<String> ranked = rankings.getOrDefault(topic, List.of());
            int hits = 0, hits5 = 0, hits10 = 0;
            double precisionSum = 0;
            for (int i = 0; i < ranked.size() && i < 1000; i++) {
                if (rel.contains(ranked.get(i))) {
                    hits++;
                    precisionSum += (double) hits / (i + 1);
                    if (i < 5) hits5++;
                    if (i < 10) hits10++;
                }
            }
            double topicAp = precisionSum / rel.size();
            ap.put(topic, topicAp);
            sumAp += topicAp;
            sumP5 += hits5 / 5.0;
            sumP10 += hits10 / 10.0;
            sumR += (double) hits / rel.size();
            n++;
        }
        if (n == 0) return new Metrics(0, 0, 0, 0, ap);
        return new Metrics(sumAp / n, sumP5 / n, sumP10 / n, sumR / n, ap);
    }

    public String row() {
        return String.format(Locale.ROOT, "%.4f  %.4f  %.4f  %.4f", map, p5, p10, recall1000);
    }
}
