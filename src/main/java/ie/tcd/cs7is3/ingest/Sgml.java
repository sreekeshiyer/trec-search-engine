package ie.tcd.cs7is3.ingest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small helpers for the TREC SGML files. The files are not valid XML (unclosed tags such as
 * {@code <F P=105>}, SGML entities such as {@code &hyph;}), so instead of an XML parser we use
 * simple, tolerant pattern matching.
 */
public final class Sgml {

    private Sgml() {
    }

    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("</?[A-Za-z][A-Za-z0-9]*(\\s[^>]*)?/?>");
    private static final Pattern ENTITY = Pattern.compile("&([A-Za-z][A-Za-z0-9]*|#[0-9]+|#[xX][0-9A-Fa-f]+);");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Map<String, Pattern> ELEMENT_CACHE = new ConcurrentHashMap<>();

    /** SGML entities used in the collection (mostly the Federal Register). Unknown ones become a space. */
    private static final Map<String, String> ENTITIES = new HashMap<>();

    static {
        String[][] pairs = {
                {"amp", "&"}, {"lt", "<"}, {"gt", ">"}, {"quot", "\""}, {"apos", "'"},
                {"hyph", "-"}, {"blank", " "}, {"space", " "}, {"sect", "§"}, {"para", "¶"},
                {"bull", "•"}, {"cent", "¢"}, {"deg", "°"}, {"times", "×"}, {"divide", "÷"},
                {"plusmn", "±"}, {"mu", "μ"}, {"reg", "®"}, {"copy", "©"}, {"ndash", "-"},
                {"mdash", "-"}, {"rsquo", "'"}, {"lsquo", "'"}, {"rdquo", "\""}, {"ldquo", "\""},
                {"frac12", "1/2"}, {"frac14", "1/4"}, {"frac34", "3/4"}, {"half", "1/2"},
                {"cir", "°"}, {"nbsp", " "}, {"ge", ">="}, {"le", "<="}, {"pound", "£"},
                {"yen", "¥"}, {"eacute", "é"}, {"egrave", "è"}, {"aacute", "á"}, {"agrave", "à"},
                {"oacute", "ó"}, {"ouml", "ö"}, {"uuml", "ü"}, {"auml", "ä"}, {"ccedil", "ç"},
                {"ntilde", "ñ"}, {"iacute", "í"}, {"uacute", "ú"}, {"ecirc", "ê"}, {"acirc", "â"},
        };
        for (String[] p : pairs) {
            ENTITIES.put(p[0], p[1]);
        }
    }

    /** Splits the content of one corpus file into its {@code <DOC> ... </DOC>} blocks. */
    public static List<String> splitDocuments(String fileContent) {
        List<String> docs = new ArrayList<>();
        int from = 0;
        while (true) {
            int start = indexOfIgnoreCase(fileContent, "<DOC>", from);
            if (start < 0) break;
            int end = indexOfIgnoreCase(fileContent, "</DOC>", start);
            if (end < 0) {
                docs.add(fileContent.substring(start + 5));   // truncated last document: keep what is there
                break;
            }
            docs.add(fileContent.substring(start + 5, end));
            from = end + 6;
        }
        return docs;
    }

    /** Raw content of the first {@code <TAG>...</TAG>} element, or "" if absent. Tag names ignore case. */
    public static String element(String text, String tag) {
        Matcher m = elementPattern(tag).matcher(text);
        return m.find() ? m.group(2) : "";
    }

    /** Raw content of every {@code <TAG>...</TAG>} element, in order. */
    public static List<String> elements(String text, String tag) {
        List<String> found = new ArrayList<>();
        Matcher m = elementPattern(tag).matcher(text);
        while (m.find()) {
            found.add(m.group(2));
        }
        return found;
    }

    /** Removes every {@code <TAG>...</TAG>} element, including its content. */
    public static String removeElements(String text, String... tags) {
        String result = text;
        for (String tag : tags) {
            result = elementPattern(tag).matcher(result).replaceAll(" ");
        }
        return result;
    }

    /**
     * Turns raw SGML content into plain text: drops comments (e.g. the Federal Register's
     * {@code <!-- PJG ... -->} typesetting codes), drops tags but keeps their text, decodes entities
     * and collapses all whitespace to single spaces.
     */
    public static String clean(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = COMMENT.matcher(raw).replaceAll(" ");
        s = TAG.matcher(s).replaceAll(" ");
        s = decodeEntities(s);
        return collapseWhitespace(s);
    }

    public static String decodeEntities(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = ENTITY.matcher(s);
        StringBuilder out = new StringBuilder(s.length());
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(entity(m.group(1))));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String entity(String name) {
        if (name.startsWith("#")) {
            try {
                int code = name.startsWith("#x") || name.startsWith("#X")
                        ? Integer.parseInt(name.substring(2), 16)
                        : Integer.parseInt(name.substring(1));
                return new String(Character.toChars(code));
            } catch (IllegalArgumentException e) {
                return " ";
            }
        }
        String value = ENTITIES.get(name);
        if (value == null) value = ENTITIES.get(name.toLowerCase());
        return value == null ? " " : value;
    }

    public static String collapseWhitespace(String s) {
        return WHITESPACE.matcher(s).replaceAll(" ").trim();
    }

    private static Pattern elementPattern(String tag) {
        return ELEMENT_CACHE.computeIfAbsent(tag.toUpperCase(), t -> Pattern.compile(
                "<" + Pattern.quote(t) + "(\\s[^>]*)?>(.*?)</" + Pattern.quote(t) + "\\s*>",
                Pattern.DOTALL | Pattern.CASE_INSENSITIVE));
    }

    private static int indexOfIgnoreCase(String haystack, String needle, int from) {
        int n = needle.length();
        for (int i = Math.max(from, 0); i <= haystack.length() - n; i++) {
            if (haystack.regionMatches(true, i, needle, 0, n)) return i;
        }
        return -1;
    }
}
