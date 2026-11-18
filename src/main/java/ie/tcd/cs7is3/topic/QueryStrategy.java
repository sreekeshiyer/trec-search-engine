package ie.tcd.cs7is3.topic;

/**
 * Retrieval query formulation strategies across topic fields.
 * Essential for the SIGIR ablation study to measure how each topic component
 * contributes to Mean Average Precision (MAP).
 */
public enum QueryStrategy {
    /**
     * Uses only the concise topic title (typically 2-4 keywords).
     * High precision, low vocabulary coverage.
     */
    TITLE_ONLY,

    /**
     * Combines topic title and description.
     * Balanced baseline used by most TREC participants.
     */
    TITLE_DESC,

    /**
     * Combines topic title, description, and filtered positive narrative clauses.
     * Drops negative guidance statements ("not relevant", "mere mention", etc.).
     */
    TITLE_DESC_NARR
}
