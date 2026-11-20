package ie.tcd.cs7is3.model;

public record Topic(
        String id,
        String title,
        String description,
        String narrative
) {
    /**
     * Helper to retrieve field text by name.
     */
    public String getField(String fieldName) {
        if (fieldName == null) return "";
        return switch (fieldName.toLowerCase().trim()) {
            case "id", "num" -> id != null ? id : "";
            case "title" -> title != null ? title : "";
            case "description", "desc" -> description != null ? description : "";
            case "narrative", "narr" -> narrative != null ? narrative : "";
            default -> "";
        };
    }

    @Override
    public String toString() {
        return String.format("Topic[id=%s, title='%s', desc_len=%d, narr_len=%d]",
                id, title,
                description != null ? description.length() : 0,
                narrative != null ? narrative.length() : 0);
    }
}
