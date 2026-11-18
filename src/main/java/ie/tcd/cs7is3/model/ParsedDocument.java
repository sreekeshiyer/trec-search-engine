package ie.tcd.cs7is3.model;

public record ParsedDocument(
        String docno,
        String title,
        String headline,
        String content
) {
    /**
     * Combines all available text into a single unified search string.
     */
    public String getAllSearchableText() {
        StringBuilder sb = new StringBuilder();
        if (title != null && !title.isBlank()) {
            sb.append(title.trim()).append(" ");
        }
        if (headline != null && !headline.isBlank()) {
            sb.append(headline.trim()).append(" ");
        }
        if (content != null && !content.isBlank()) {
            sb.append(content.trim());
        }
        return sb.toString().trim();
    }
}
