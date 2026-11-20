package ie.tcd.cs7is3.topic;

import ie.tcd.cs7is3.model.Topic;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SGML Parser for official TREC evaluation topics (&lt;top&gt; ... &lt;/top&gt;).
 *
 * <p>Handles multi-line fields, irregular spacing, and extracts clean topic
 * identifiers, titles, descriptions, and assessor narratives.
 */
public class TopicParser {

    private static final Pattern NUM_PATTERN = Pattern.compile("(?i)(?:Number:\\s*)?(\\d+)");
    private static final Pattern DESC_PREFIX = Pattern.compile("(?i)^\\s*Description:\\s*");
    private static final Pattern NARR_PREFIX = Pattern.compile("(?i)^\\s*Narrative:\\s*");

    /**
     * Parses a TREC topics file from disk.
     *
     * @param filePath Path to the topics file.
     * @return List of parsed Topic objects.
     * @throws IOException If the file cannot be read.
     */
    public List<Topic> parseFile(Path filePath) throws IOException {
        String content = Files.readString(filePath, StandardCharsets.UTF_8);
        return parseString(content);
    }

    /**
     * Parses TREC topics from an in-memory string.
     *
     * @param rawContent Raw text containing one or more &lt;top&gt; blocks.
     * @return List of parsed Topic objects.
     */
    public List<Topic> parseString(String rawContent) {
        List<Topic> topics = new ArrayList<>();
        if (rawContent == null || rawContent.isBlank()) {
            return topics;
        }

        try (BufferedReader reader = new BufferedReader(new StringReader(rawContent))) {
            String line;
            boolean inTop = false;
            String currentTag = "";

            String id = "";
            StringBuilder titleBuilder = new StringBuilder();
            StringBuilder descBuilder = new StringBuilder();
            StringBuilder narrBuilder = new StringBuilder();

            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();

                if (trimmed.equalsIgnoreCase("<top>")) {
                    inTop = true;
                    currentTag = "";
                    id = "";
                    titleBuilder.setLength(0);
                    descBuilder.setLength(0);
                    narrBuilder.setLength(0);
                    continue;
                }

                if (trimmed.equalsIgnoreCase("</top>")) {
                    if (inTop && !id.isEmpty()) {
                        String cleanDesc = cleanField(descBuilder.toString(), DESC_PREFIX);
                        String cleanNarr = cleanField(narrBuilder.toString(), NARR_PREFIX);
                        String cleanTitle = titleBuilder.toString().replaceAll("\\s+", " ").trim();

                        topics.add(new Topic(id, cleanTitle, cleanDesc, cleanNarr));
                    }
                    inTop = false;
                    currentTag = "";
                    continue;
                }

                if (!inTop) {
                    continue;
                }

                // Identify field opening tags
                if (trimmed.toLowerCase().startsWith("<num>")) {
                    currentTag = "num";
                    String text = trimmed.substring(5).trim();
                    Matcher m = NUM_PATTERN.matcher(text);
                    if (m.find()) {
                        id = m.group(1);
                    } else if (!text.isEmpty()) {
                        id = text;
                    }
                    continue;
                } else if (trimmed.toLowerCase().startsWith("<title>")) {
                    currentTag = "title";
                    String text = trimmed.substring(7).trim();
                    if (!text.isEmpty()) {
                        titleBuilder.append(text).append(" ");
                    }
                    continue;
                } else if (trimmed.toLowerCase().startsWith("<desc>")) {
                    currentTag = "desc";
                    String text = trimmed.substring(6).trim();
                    if (!text.isEmpty()) {
                        descBuilder.append(text).append(" ");
                    }
                    continue;
                } else if (trimmed.toLowerCase().startsWith("<narr>")) {
                    currentTag = "narr";
                    String text = trimmed.substring(6).trim();
                    if (!text.isEmpty()) {
                        narrBuilder.append(text).append(" ");
                    }
                    continue;
                }

                // If not a new tag, append to current multi-line field
                if (!trimmed.isEmpty()) {
                    switch (currentTag) {
                        case "num" -> {
                            if (id.isEmpty()) {
                                Matcher m = NUM_PATTERN.matcher(trimmed);
                                if (m.find()) id = m.group(1);
                            }
                        }
                        case "title" -> titleBuilder.append(trimmed).append(" ");
                        case "desc" -> descBuilder.append(trimmed).append(" ");
                        case "narr" -> narrBuilder.append(trimmed).append(" ");
                    }
                }
            }
        } catch (IOException e) {
            // StringReader does not throw real IOExceptions
            throw new RuntimeException("Error parsing topics: " + e.getMessage(), e);
        }

        return topics;
    }

    private String cleanField(String raw, Pattern prefixPattern) {
        String cleaned = prefixPattern.matcher(raw.trim()).replaceFirst("");
        return cleaned.replaceAll("\\s+", " ").trim();
    }
}
