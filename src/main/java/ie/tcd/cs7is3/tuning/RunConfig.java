package ie.tcd.cs7is3.tuning;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One retrieval configuration. Its label is also its text form, so a configuration printed by the tuner can be
 * passed back with {@code --config}, e.g.
 * {@code porter@bm25:k1=0.9,b=0.4|q:t=1,d=1,n=0,tb=0,lb=0,ph=0,slop=8|rm3:docs=10,terms=20,w=0.5,min=1}.
 *
 * @param index      name of the index to search (one per analyzer); "" = the first index given
 * @param model      similarity spec understood by {@link ie.tcd.cs7is3.retrieval.ModelFactory}
 * @param wTitle     weight of terms from the topic title
 * @param wDesc      weight of terms from the description
 * @param wNarr      weight of terms from the positive part of the narrative
 * @param titleBoost extra weight for matching a query term in the headline field (0 = off)
 * @param leadBoost  extra weight for matching a query term in the lead field (headline + first words)
 * @param phrase     weight of proximity clauses for adjacent title terms (0 = off)
 * @param slop       proximity window for those clauses
 * @param fbDocs     RM3 feedback documents (0 = no feedback)
 * @param fbTerms    RM3 expansion terms
 * @param origWeight RM3 weight of the original query (1 - origWeight goes to expansion terms)
 * @param minDocs    an expansion term must occur in at least this many feedback documents
 */
public record RunConfig(String index, String model, double wTitle, double wDesc, double wNarr, double titleBoost,
                        double leadBoost, double phrase, int slop, int fbDocs, int fbTerms, double origWeight,
                        int minDocs) {

    public static RunConfig defaults() {
        return new RunConfig("", "bm25", 1, 1, 0, 0, 0, 0, 8, 0, 20, 0.5, 1);
    }

    public RunConfig withIndex(String i) {
        return new RunConfig(i, model, wTitle, wDesc, wNarr, titleBoost, leadBoost, phrase, slop, fbDocs, fbTerms, origWeight, minDocs);
    }

    public RunConfig withModel(String m) {
        return new RunConfig(index, m, wTitle, wDesc, wNarr, titleBoost, leadBoost, phrase, slop, fbDocs, fbTerms, origWeight, minDocs);
    }

    public RunConfig withQuery(double t, double d, double n) {
        return new RunConfig(index, model, t, d, n, titleBoost, leadBoost, phrase, slop, fbDocs, fbTerms, origWeight, minDocs);
    }

    public RunConfig withTitleBoost(double tb) {
        return new RunConfig(index, model, wTitle, wDesc, wNarr, tb, leadBoost, phrase, slop, fbDocs, fbTerms, origWeight, minDocs);
    }

    public RunConfig withLeadBoost(double lb) {
        return new RunConfig(index, model, wTitle, wDesc, wNarr, titleBoost, lb, phrase, slop, fbDocs, fbTerms, origWeight, minDocs);
    }

    public RunConfig withPhrase(double ph, int s) {
        return new RunConfig(index, model, wTitle, wDesc, wNarr, titleBoost, leadBoost, ph, s, fbDocs, fbTerms, origWeight, minDocs);
    }

    public RunConfig withRm3(int docs, int terms, double w, int min) {
        return new RunConfig(index, model, wTitle, wDesc, wNarr, titleBoost, leadBoost, phrase, slop, docs, terms, w, min);
    }

    /** Model family, used to pick one run per family for fusion: "bm25", "lmd", "dfr-gb", ... */
    public String family() {
        int colon = model.indexOf(':');
        return colon < 0 ? model : model.substring(0, colon);
    }

    public String label() {
        String q = String.format(Locale.ROOT, "q:t=%s,d=%s,n=%s,tb=%s,lb=%s,ph=%s,slop=%d",
                num(wTitle), num(wDesc), num(wNarr), num(titleBoost), num(leadBoost), num(phrase), slop);
        String fb = fbDocs <= 0 ? "rm3:off"
                : String.format(Locale.ROOT, "rm3:docs=%d,terms=%d,w=%s,min=%d", fbDocs, fbTerms, num(origWeight), minDocs);
        return (index.isEmpty() ? "" : index + "@") + model + "|" + q + "|" + fb;
    }

    /** Parses a label produced by {@link #label()}. */
    public static RunConfig parse(String label) {
        String[] parts = label.trim().split("\\|");
        if (parts.length != 3 || !parts[1].startsWith("q:") || !parts[2].startsWith("rm3:")) {
            throw new IllegalArgumentException("Bad config '" + label + "'. Expected [index@]model|q:...|rm3:...");
        }
        String index = "";
        String model = parts[0];
        int at = model.indexOf('@');
        if (at >= 0) {
            index = model.substring(0, at);
            model = model.substring(at + 1);
        }
        Map<String, String> q = kv(parts[1].substring(2));
        RunConfig c = defaults().withIndex(index).withModel(model)
                .withQuery(d(q, "t", 1), d(q, "d", 1), d(q, "n", 0))
                .withTitleBoost(d(q, "tb", 0))
                .withLeadBoost(d(q, "lb", 0))
                .withPhrase(d(q, "ph", 0), (int) d(q, "slop", 8));
        String fb = parts[2].substring(4);
        if (fb.equals("off")) return c.withRm3(0, 20, 0.5, 1);
        Map<String, String> r = kv(fb);
        return c.withRm3((int) d(r, "docs", 10), (int) d(r, "terms", 20), d(r, "w", 0.5), (int) d(r, "min", 1));
    }

    private static Map<String, String> kv(String s) {
        Map<String, String> m = new HashMap<>();
        for (String p : s.split(",")) {
            String[] x = p.split("=", 2);
            if (x.length == 2) m.put(x[0].trim(), x[1].trim());
        }
        return m;
    }

    private static double d(Map<String, String> m, String k, double def) {
        return m.containsKey(k) ? Double.parseDouble(m.get(k)) : def;
    }

    private static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%s", v);
    }
}
