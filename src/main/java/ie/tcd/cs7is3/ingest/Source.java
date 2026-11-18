package ie.tcd.cs7is3.ingest;

import java.util.Locale;
import java.util.Optional;

/**
 * The four collections in the CS7IS3 Assignment 2 corpus (TREC disks 4 and 5, minus the Congressional Record).
 *
 * <p>{@code expectedDocs} are the standard document counts for these collections; {@link CorpusTool}
 * compares the parsed counts against them as a sanity check.
 */
public enum Source {

    FT("Financial Times", "ft", "FT", 210_158),
    FR94("Federal Register", "fr94", "FR94", 55_630),
    FBIS("Foreign Broadcast Information Service", "fbis", "FBIS", 130_471),
    LATIMES("Los Angeles Times", "latimes", "LA", 131_896);

    private final String displayName;
    private final String directoryName;
    private final String docnoPrefix;
    private final int expectedDocs;

    Source(String displayName, String directoryName, String docnoPrefix, int expectedDocs) {
        this.displayName = displayName;
        this.directoryName = directoryName;
        this.docnoPrefix = docnoPrefix;
        this.expectedDocs = expectedDocs;
    }

    public String displayName() {
        return displayName;
    }

    public String directoryName() {
        return directoryName;
    }

    public int expectedDocs() {
        return expectedDocs;
    }

    /** Folder name in the corpus ("ft", "fr94", "fbis", "latimes") to source, ignoring case. */
    public static Optional<Source> fromDirectoryName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (Source s : values()) {
            if (s.directoryName.equals(lower)) {
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    /** Fallback: work out the source from a DOCNO such as FT911-1, FR940104-0-00001, FBIS3-1, LA010189-0001. */
    public static Optional<Source> fromDocno(String docno) {
        String upper = docno.trim().toUpperCase(Locale.ROOT);
        // FR94 before FT is not needed (different prefixes) but FBIS must be checked before anything shorter
        if (upper.startsWith("FBIS")) return Optional.of(FBIS);
        if (upper.startsWith("FR94")) return Optional.of(FR94);
        if (upper.startsWith("FT")) return Optional.of(FT);
        if (upper.startsWith("LA")) return Optional.of(LATIMES);
        return Optional.empty();
    }

    public TrecParser parser() {
        switch (this) {
            case FT:
                return new FinancialTimesParser();
            case FR94:
                return new FederalRegisterParser();
            case FBIS:
                return new FbisParser();
            default:
                return new LaTimesParser();
        }
    }
}
