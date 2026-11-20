package ie.tcd.cs7is3.retrieval;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.CharArraySet;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.en.EnglishPossessiveFilter;
import org.apache.lucene.analysis.en.KStemFilter;
import org.apache.lucene.analysis.en.PorterStemFilter;
import org.apache.lucene.analysis.standard.StandardTokenizer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.Tokenizer;
import org.apache.lucene.analysis.core.LowerCaseFilter;
import org.apache.lucene.analysis.core.StopFilter;
import org.apache.lucene.analysis.miscellaneous.ASCIIFoldingFilter;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.analysis.snowball.SnowballFilter;
import org.tartarus.snowball.ext.EnglishStemmer;

import java.util.Locale;
import java.util.Set;

/**
 * Analyzer variants for indexing experiments. The chosen analyzer must also be used
 * when parsing queries against the resulting index.
 */
public final class AnalyzerFactory {

    private static final CharArraySet NEWS_STOP_WORDS = createNewsStopWords();

    private AnalyzerFactory() {}

    public static Analyzer create(String name) {
        if (name == null) {
            throw new IllegalArgumentException("Analyzer name cannot be null.");
        }

        return switch (name.toLowerCase(Locale.ROOT)) {
            case "standard" -> new StandardAnalyzer();
            case "english", "porter" -> stemmingAnalyzer(EnglishAnalyzer.ENGLISH_STOP_WORDS_SET, Stemmer.PORTER);
            case "kstem" -> stemmingAnalyzer(EnglishAnalyzer.ENGLISH_STOP_WORDS_SET, Stemmer.KSTEM);
            case "snowball" -> stemmingAnalyzer(EnglishAnalyzer.ENGLISH_STOP_WORDS_SET, Stemmer.SNOWBALL);
            case "news", "news-porter" -> stemmingAnalyzer(NEWS_STOP_WORDS, Stemmer.PORTER);
            case "news-kstem" -> stemmingAnalyzer(NEWS_STOP_WORDS, Stemmer.KSTEM);
            case "news-snowball" -> stemmingAnalyzer(NEWS_STOP_WORDS, Stemmer.SNOWBALL);
            case "trec-porter" -> trecAnalyzer(Stemmer.PORTER);
            case "trec-kstem" -> trecAnalyzer(Stemmer.KSTEM);
            case "trec-snowball" -> trecAnalyzer(Stemmer.SNOWBALL);
            default -> throw new IllegalArgumentException("Unknown analyzer '" + name
                    + "'. Use standard, english, porter, kstem, snowball, news-porter, news-kstem, news-snowball, "
                    + "trec-porter, trec-kstem or trec-snowball.");
        };
    }

    private static Analyzer stemmingAnalyzer(CharArraySet stopWords, Stemmer stemmer) {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String fieldName) {
                Tokenizer tokenizer = new StandardTokenizer();
                TokenStream stream = new EnglishPossessiveFilter(tokenizer);
                stream = new LowerCaseFilter(stream);
                stream = new StopFilter(stream, stopWords);
                stream = switch (stemmer) {
                    case PORTER -> new PorterStemFilter(stream);
                    case KSTEM -> new KStemFilter(stream);
                    case SNOWBALL -> new SnowballFilter(stream, new EnglishStemmer());
                };
                return new TokenStreamComponents(tokenizer, stream);
            }
        };
    }

    /**
     * TREC news analyzer: like the news analyzers, plus ASCII folding (accented names such as "Pérez de Cuéllar"
     * match their unaccented spellings) and a larger stop list of English function words, so query
     * words like "what", "would" or "about" do not add noise.
     */
    private static Analyzer trecAnalyzer(Stemmer stemmer) {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String fieldName) {
                Tokenizer tokenizer = new StandardTokenizer();
                TokenStream stream = new EnglishPossessiveFilter(tokenizer);
                stream = new ASCIIFoldingFilter(stream);
                stream = new LowerCaseFilter(stream);
                stream = new StopFilter(stream, TREC_STOP_WORDS);
                stream = switch (stemmer) {
                    case PORTER -> new PorterStemFilter(stream);
                    case KSTEM -> new KStemFilter(stream);
                    case SNOWBALL -> new SnowballFilter(stream, new EnglishStemmer());
                };
                return new TokenStreamComponents(tokenizer, stream);
            }
        };
    }

    private static final CharArraySet TREC_STOP_WORDS = createTrecStopWords();

    private static CharArraySet createTrecStopWords() {
        CharArraySet words = new CharArraySet(NEWS_STOP_WORDS, true);
        // common English function words (deliberately excludes "us", "may", "will"-like content homographs
        // that are not already in Lucene's list)
        words.addAll(java.util.List.of(
                "about", "above", "after", "again", "against", "all", "am", "any", "because", "been", "before",
                "being", "below", "between", "both", "can", "could", "did", "do", "does", "doing", "down", "during",
                "each", "few", "from", "further", "had", "has", "have", "having", "he", "her", "here", "hers",
                "herself", "him", "himself", "his", "how", "i", "its", "itself", "just", "me", "more", "most", "my",
                "myself", "nor", "now", "off", "once", "only", "other", "our", "ours", "ourselves", "out", "over",
                "own", "same", "she", "should", "so", "some", "than", "theirs", "them", "themselves", "those",
                "through", "too", "under", "until", "up", "very", "we", "were", "what", "when", "where", "which",
                "while", "who", "whom", "why", "would", "you", "your", "yours", "yourself", "yourselves", "also",
                "however", "since", "upon", "whether", "within", "without", "yet"));
        return CharArraySet.unmodifiableSet(words);
    }

    private static CharArraySet createNewsStopWords() {
        CharArraySet words = new CharArraySet(EnglishAnalyzer.ENGLISH_STOP_WORDS_SET, true);
        words.addAll(Set.of("said", "says", "according"));
        return CharArraySet.unmodifiableSet(words);
    }

    private enum Stemmer {
        PORTER,
        KSTEM,
        SNOWBALL
    }
}
