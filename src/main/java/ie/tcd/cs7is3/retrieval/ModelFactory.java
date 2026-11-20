package ie.tcd.cs7is3.retrieval;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.apache.lucene.search.similarities.AfterEffectL;
import org.apache.lucene.search.similarities.BM25Similarity;
import org.apache.lucene.search.similarities.BasicModelIn;
import org.apache.lucene.search.similarities.ClassicSimilarity;
import org.apache.lucene.search.similarities.DFRSimilarity;
import org.apache.lucene.search.similarities.DistributionLL;
import org.apache.lucene.search.similarities.IBSimilarity;
import org.apache.lucene.search.similarities.LMDirichletSimilarity;
import org.apache.lucene.search.similarities.LMJelinekMercerSimilarity;
import org.apache.lucene.search.similarities.LambdaDF;
import org.apache.lucene.search.similarities.NormalizationH2;
import org.apache.lucene.search.similarities.Similarity;

/**
 * Turns a short text "model spec" into a Lucene Similarity (the retrieval model).
 *
 * Spec format:  name  or  name:param=value,param=value
 *   bm25                 BM25, Lucene defaults (k1 = 1.2, b = 0.75)
 *   bm25:k1=0.9,b=0.4    BM25 with chosen parameters
 *   vsm                  ClassicSimilarity (TF-IDF vector space model)
 *   lmd:mu=1000          Language model, Dirichlet smoothing (default mu = 2000)
 *   lmjm:lambda=0.7      Language model, Jelinek-Mercer smoothing (default lambda = 0.7)
 *   dfr:c=1.0            Divergence From Randomness: In + L + H2 (default c = 1.0)
 *   ib:c=1.0             Information-Based model: LL + DF + H2 (default c = 1.0)
 *
 * All of these models store the same length information at index time,
 * so one index can be searched with every model without re-indexing.
 */
public final class ModelFactory {

    private ModelFactory() {}

    public static Similarity create(String spec) {
        String name = nameOf(spec);
        Map<String, Float> p = paramsOf(spec);

        switch (name) {
            case "bm25":
                return new BM25Similarity(get(p, "k1", 1.2f), get(p, "b", 0.75f));
            case "vsm":
                return new ClassicSimilarity();
            case "lmd":
                return new LMDirichletSimilarity(get(p, "mu", 2000f));
            case "lmjm":
                return new LMJelinekMercerSimilarity(get(p, "lambda", 0.7f));
            case "dfr":
                return new DFRSimilarity(new BasicModelIn(), new AfterEffectL(),
                        new NormalizationH2(get(p, "c", 1.0f)));
            case "ib":
                return new IBSimilarity(new DistributionLL(), new LambdaDF(),
                        new NormalizationH2(get(p, "c", 1.0f)));
            default:
                throw new IllegalArgumentException(
                        "Unknown model '" + name + "'. Use bm25, vsm, lmd, lmjm, dfr or ib.");
        }
    }

    /** A file-name-safe run tag, e.g. "bm25:k1=0.9,b=0.4" becomes "bm25_k1-0.9_b-0.4". */
    public static String runTag(String spec) {
        return spec.replace(':', '_').replace(',', '_').replace('=', '-');
    }

    private static String nameOf(String spec) {
        int colon = spec.indexOf(':');
        String name = colon < 0 ? spec : spec.substring(0, colon);
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static Map<String, Float> paramsOf(String spec) {
        Map<String, Float> params = new HashMap<>();
        int colon = spec.indexOf(':');
        if (colon < 0) {
            return params;
        }
        for (String pair : spec.substring(colon + 1).split(",")) {
            String[] kv = pair.split("=");
            if (kv.length != 2) {
                throw new IllegalArgumentException("Bad parameter '" + pair + "' in model spec '" + spec + "'");
            }
            params.put(kv[0].trim().toLowerCase(Locale.ROOT), Float.parseFloat(kv[1].trim()));
        }
        return params;
    }

    private static float get(Map<String, Float> params, String key, float defaultValue) {
        return params.getOrDefault(key, defaultValue);
    }
}
