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
            default -> throw new IllegalArgumentException("Unknown analyzer '" + name
                    + "'. Use standard, english, porter, kstem, snowball, news-porter, news-kstem, or news-snowball.");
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
