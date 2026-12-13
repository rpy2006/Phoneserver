package com.yadaventerprise.phoneserver.util;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Extracts readable text from document containers (DOCX, XLSX, PPTX, OpenDocument
 * and EPUB) without pulling in an office-rendering dependency.
 *
 * <p>The extractor is deliberately defensive: archive entries are bounded, only
 * known parts are read, and the returned text is capped so a malformed or
 * "zip bomb" document cannot freeze the preview screen.</p>
 */
public final class DocumentTextExtractor {

    public static final int MAX_TEXT_CHARS = 500_000;
    private static final long MAX_ENTRY_BYTES = 16L * 1024 * 1024;
    private static final int MAX_ARCHIVE_ENTRIES = 4000;

    private static final Pattern XML_TAG = Pattern.compile("<[^>]*>");
    private static final Pattern DOCX_TAB = Pattern.compile("<w:tab\\b[^>]*/>");
    private static final Pattern DOCX_BREAK = Pattern.compile("<w:br\\b[^>]*/>");
    private static final Pattern DOCX_PARAGRAPH = Pattern.compile("</w:p>");
    private static final Pattern DOCX_ROW = Pattern.compile("</w:tr>");
    private static final Pattern DOCX_CELL = Pattern.compile("</w:tc>");
    private static final Pattern PPTX_PARAGRAPH = Pattern.compile("</a:p>");
    private static final Pattern ODF_PARAGRAPH = Pattern.compile("</(?:text|table):(?:p|h|list-item|table-row)>");
    private static final Pattern ODF_CELL = Pattern.compile("</table:table-cell>");
    private static final Pattern ODF_TAB = Pattern.compile("<text:tab\\b[^>]*/>");
    private static final Pattern ODF_BREAK = Pattern.compile("<text:line-break\\b[^>]*/>");
    private static final Pattern ODF_SPACE = Pattern.compile("<text:s\\b([^>]*)/>");
    private static final Pattern SCRIPT_BLOCK = Pattern.compile("(?is)<(script|style)\\b[^>]*>.*?</\\1>");
    private static final Pattern BLOCK_TAG = Pattern.compile("(?i)</(?:p|div|h[1-6]|li|tr|section|article|blockquote)>|<br\\s*/?>");
    private static final Pattern EPUB_HTML = Pattern.compile("(?i).+\\.(?:xhtml|html|htm)");

    private static final Pattern SHEET_FILE = Pattern.compile("xl/worksheets/sheet(\\d+)\\.xml");
    private static final Pattern SLIDE_FILE = Pattern.compile("ppt/slides/slide(\\d+)\\.xml");
    private static final Pattern SI_BLOCK = Pattern.compile("(?s)<si\\b[^>]*>(.*?)</si>");
    private static final Pattern T_ELEMENT = Pattern.compile("(?s)<t\\b[^>]*>(.*?)</t>");
    private static final Pattern ROW_BLOCK = Pattern.compile("(?s)<row\\b[^>]*>(.*?)</row>");
    private static final Pattern CELL_BLOCK = Pattern.compile("(?s)<c\\b([^>]*?)(?:/>|>(.*?)</c>)");
    private static final Pattern CELL_REF = Pattern.compile("\\br=\"([A-Z]+)\\d+\"");
    private static final Pattern VALUE_ELEMENT = Pattern.compile("(?s)<v\\b[^>]*>(.*?)</v>");
    private static final Pattern INLINE_STRING = Pattern.compile("(?s)<is\\b[^>]*>(.*?)</is>");

    private DocumentTextExtractor() {
    }

    public enum Format { DOCX, XLSX, PPTX, ODT, ODS, ODP, EPUB }

    public static Format formatOf(String filename) {
        String ext = FileTypeUtils.extension(filename == null ? "" : filename);
        switch (ext) {
            case "docx": return Format.DOCX;
            case "xlsx": return Format.XLSX;
            case "pptx": return Format.PPTX;
            case "odt": return Format.ODT;
            case "ods": return Format.ODS;
            case "odp": return Format.ODP;
            case "epub": return Format.EPUB;
            default: return null;
        }
    }

    public static boolean isSupported(String filename) {
        return formatOf(filename) != null;
    }

    public static String extract(File file, String filename) throws IOException {
        Format format = formatOf(filename);
        if (format == null) throw new IOException("Unsupported document format");
        if (file == null || !file.isFile()) throw new IOException("File not found");
        ZipFile zip = null;
        try {
            zip = new ZipFile(file);
            switch (format) {
                case DOCX: return limit(extractDocx(zip));
                case XLSX: return limit(extractXlsx(zip));
                case PPTX: return limit(extractPptx(zip));
                case ODT:
                case ODS:
                case ODP: return limit(extractOpenDocument(zip));
                case EPUB: return limit(extractEpub(zip));
                default: throw new IOException("Unsupported document format");
            }
        } catch (ZipException e) {
            throw new IOException("This does not look like a valid document", e);
        } finally {
            if (zip != null) {
                try { zip.close(); } catch (Exception ignored) { }
            }
        }
    }

    // ---- DOCX ----

    private static String extractDocx(ZipFile zip) throws IOException {
        String xml = readEntry(zip, "word/document.xml");
        if (xml == null || xml.isEmpty()) throw new IOException("The Word document body is missing");
        String text = xml;
        text = DOCX_TAB.matcher(text).replaceAll("\t");
        text = DOCX_BREAK.matcher(text).replaceAll("\n");
        text = DOCX_PARAGRAPH.matcher(text).replaceAll("\n");
        text = DOCX_ROW.matcher(text).replaceAll("\n");
        text = DOCX_CELL.matcher(text).replaceAll("\t");
        text = XML_TAG.matcher(text).replaceAll("");
        return tidy(decodeEntities(text));
    }

    // ---- XLSX ----

    private static String extractXlsx(ZipFile zip) throws IOException {
        List<String> shared = parseSharedStrings(readEntry(zip, "xl/sharedStrings.xml"));
        List<String> sheets = matchingEntries(zip, SHEET_FILE);
        if (sheets.isEmpty()) throw new IOException("The spreadsheet has no worksheets");
        StringBuilder out = new StringBuilder();
        int index = 1;
        for (String entry : sheets) {
            String xml = readEntry(zip, entry);
            if (xml == null) continue;
            out.append("--- Sheet ").append(index).append(" ---\n");
            out.append(parseSheet(xml, shared)).append('\n');
            index++;
            if (out.length() > MAX_TEXT_CHARS * 2) break;
        }
        return tidy(out.toString());
    }

    private static List<String> parseSharedStrings(String xml) {
        List<String> strings = new ArrayList<>();
        if (xml == null) return strings;
        Matcher si = SI_BLOCK.matcher(xml);
        while (si.find()) {
            StringBuilder value = new StringBuilder();
            Matcher t = T_ELEMENT.matcher(si.group(1));
            while (t.find()) value.append(decodeEntities(t.group(1)));
            strings.add(value.toString());
            if (strings.size() >= 200_000) break;
        }
        return strings;
    }

    private static String parseSheet(String xml, List<String> shared) {
        StringBuilder out = new StringBuilder();
        Matcher rows = ROW_BLOCK.matcher(xml);
        while (rows.find()) {
            TreeMap<Integer, String> cells = new TreeMap<>();
            Matcher cell = CELL_BLOCK.matcher(rows.group(1));
            int fallbackColumn = 0;
            while (cell.find()) {
                String attrs = cell.group(1) == null ? "" : cell.group(1);
                String body = cell.group(2) == null ? "" : cell.group(2);
                int column = fallbackColumn;
                Matcher ref = CELL_REF.matcher(attrs);
                if (ref.find()) column = columnIndex(ref.group(1));
                fallbackColumn = column + 1;
                String type = attribute(attrs, "t");
                String raw = null;
                Matcher v = VALUE_ELEMENT.matcher(body);
                if (v.find()) {
                    raw = decodeEntities(v.group(1));
                } else if ("inlineStr".equals(type) || body.contains("<is")) {
                    Matcher is = INLINE_STRING.matcher(body);
                    if (is.find()) {
                        StringBuilder inline = new StringBuilder();
                        Matcher t = T_ELEMENT.matcher(is.group(1));
                        while (t.find()) inline.append(decodeEntities(t.group(1)));
                        raw = inline.toString();
                    }
                }
                String value = raw == null ? "" : raw;
                if ("s".equals(type)) {
                    try {
                        int idx = Integer.parseInt(value.trim());
                        value = idx >= 0 && idx < shared.size() ? shared.get(idx) : "";
                    } catch (Exception ignored) {
                        value = "";
                    }
                }
                if (!value.isEmpty()) cells.put(column, value);
            }
            if (cells.isEmpty()) continue;
            int last = cells.lastKey();
            StringBuilder line = new StringBuilder();
            for (int i = 0; i <= last; i++) {
                if (i > 0) line.append('\t');
                String value = cells.get(i);
                line.append(value == null ? "" : value.replace('\n', ' ').replace('\t', ' '));
            }
            out.append(line).append('\n');
            if (out.length() > MAX_TEXT_CHARS * 2) break;
        }
        return out.toString();
    }

    private static int columnIndex(String letters) {
        int value = 0;
        for (int i = 0; i < letters.length(); i++) {
            char c = letters.charAt(i);
            if (c < 'A' || c > 'Z') return value;
            value = value * 26 + (c - 'A' + 1);
        }
        return Math.max(0, value - 1);
    }

    // ---- PPTX ----

    private static String extractPptx(ZipFile zip) throws IOException {
        List<String> slides = matchingEntries(zip, SLIDE_FILE);
        if (slides.isEmpty()) throw new IOException("The presentation has no slides");
        StringBuilder out = new StringBuilder();
        int index = 1;
        for (String entry : slides) {
            String xml = readEntry(zip, entry);
            if (xml == null) continue;
            String text = PPTX_PARAGRAPH.matcher(xml).replaceAll("\n");
            text = XML_TAG.matcher(text).replaceAll("");
            text = tidy(decodeEntities(text));
            out.append("Slide ").append(index).append('\n').append(text).append("\n\n");
            index++;
            if (out.length() > MAX_TEXT_CHARS * 2) break;
        }
        return out.toString();
    }

    // ---- OpenDocument ----

    private static String extractOpenDocument(ZipFile zip) throws IOException {
        String xml = readEntry(zip, "content.xml");
        if (xml == null) throw new IOException("The document content is missing");
        Matcher space = ODF_SPACE.matcher(xml);
        StringBuffer withSpaces = new StringBuffer();
        while (space.find()) {
            int count = 1;
            String attrs = space.group(1) == null ? "" : space.group(1);
            String c = attribute(attrs, "text:c");
            if (c != null) {
                try { count = Math.max(1, Math.min(200, Integer.parseInt(c.trim()))); } catch (Exception ignored) { }
            }
            StringBuilder replacement = new StringBuilder();
            for (int i = 0; i < count; i++) replacement.append(' ');
            space.appendReplacement(withSpaces, Matcher.quoteReplacement(replacement.toString()));
        }
        space.appendTail(withSpaces);
        String text = withSpaces.toString();
        text = ODF_TAB.matcher(text).replaceAll("\t");
        text = ODF_BREAK.matcher(text).replaceAll("\n");
        text = ODF_CELL.matcher(text).replaceAll("\t");
        text = ODF_PARAGRAPH.matcher(text).replaceAll("\n");
        text = XML_TAG.matcher(text).replaceAll("");
        return tidy(decodeEntities(text));
    }

    // ---- EPUB ----

    private static String extractEpub(ZipFile zip) throws IOException {
        List<String> pages = new ArrayList<>();
        java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
        int scanned = 0;
        while (entries.hasMoreElements()) {
            if (++scanned > MAX_ARCHIVE_ENTRIES) break;
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) continue;
            String name = entry.getName();
            if (EPUB_HTML.matcher(name).matches()) pages.add(name);
        }
        if (pages.isEmpty()) throw new IOException("The EPUB has no readable pages");
        Collections.sort(pages, naturalOrder());
        StringBuilder out = new StringBuilder();
        for (String page : pages) {
            String html = readEntry(zip, page);
            if (html == null) continue;
            html = SCRIPT_BLOCK.matcher(html).replaceAll(" ");
            html = BLOCK_TAG.matcher(html).replaceAll("\n");
            html = XML_TAG.matcher(html).replaceAll("");
            String text = tidy(decodeEntities(html));
            if (text.isEmpty()) continue;
            out.append(text).append("\n\n");
            if (out.length() > MAX_TEXT_CHARS * 2) break;
        }
        return out.toString();
    }

    // ---- shared helpers ----

    private static List<String> matchingEntries(ZipFile zip, Pattern pattern) {
        final Map<Integer, String> found = new TreeMap<>();
        java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
        int scanned = 0;
        while (entries.hasMoreElements()) {
            if (++scanned > MAX_ARCHIVE_ENTRIES) break;
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) continue;
            Matcher m = pattern.matcher(entry.getName());
            if (m.matches()) {
                try { found.put(Integer.parseInt(m.group(1)), entry.getName()); } catch (Exception ignored) { }
            }
        }
        return new ArrayList<>(found.values());
    }

    /** Orders {@code chapter2.xhtml} before {@code chapter10.xhtml}. */
    private static Comparator<String> naturalOrder() {
        return new Comparator<String>() {
            @Override public int compare(String a, String b) {
                int i = 0, j = 0;
                while (i < a.length() && j < b.length()) {
                    char ca = a.charAt(i), cb = b.charAt(j);
                    if (Character.isDigit(ca) && Character.isDigit(cb)) {
                        int si = i, sj = j;
                        while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                        while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                        String na = a.substring(si, i), nb = b.substring(sj, j);
                        int cmp = Long.compare(parseLong(na), parseLong(nb));
                        if (cmp != 0) return cmp;
                    } else {
                        int cmp = Character.toLowerCase(ca) - Character.toLowerCase(cb);
                        if (cmp != 0) return cmp;
                        i++;
                        j++;
                    }
                }
                return Integer.compare(a.length(), b.length());
            }
        };
    }

    private static long parseLong(String digits) {
        try { return Long.parseLong(digits); } catch (Exception ignored) { return Long.MAX_VALUE; }
    }

    private static String readEntry(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.isDirectory()) return null;
        long declared = entry.getSize();
        if (declared > MAX_ENTRY_BYTES) throw new IOException("Document part is too large to preview");
        InputStream in = null;
        try {
            in = zip.getInputStream(entry);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_ENTRY_BYTES) throw new IOException("Document part is too large to preview");
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
    }

    private static String attribute(String attrs, String name) {
        if (attrs == null) return null;
        Matcher m = Pattern.compile("\\b" + Pattern.quote(name) + "=\"([^\"]*)\"").matcher(attrs);
        return m.find() ? m.group(1) : null;
    }

    static String decodeEntities(String value) {
        if (value == null || value.indexOf('&') < 0) return value == null ? "" : value;
        StringBuilder out = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (c != '&') { out.append(c); i++; continue; }
            int semi = value.indexOf(';', i + 1);
            if (semi < 0 || semi - i > 12) { out.append(c); i++; continue; }
            String entity = value.substring(i + 1, semi);
            String replacement = entityValue(entity);
            if (replacement == null) { out.append(c); i++; continue; }
            out.append(replacement);
            i = semi + 1;
        }
        return out.toString();
    }

    private static String entityValue(String entity) {
        if (entity.equals("amp")) return "&";
        if (entity.equals("lt")) return "<";
        if (entity.equals("gt")) return ">";
        if (entity.equals("quot")) return "\"";
        if (entity.equals("apos")) return "'";
        if (entity.equals("nbsp")) return " ";
        if (entity.startsWith("#x") || entity.startsWith("#X")) {
            try { return new String(Character.toChars(Integer.parseInt(entity.substring(2), 16))); }
            catch (Exception ignored) { return null; }
        }
        if (entity.startsWith("#")) {
            try { return new String(Character.toChars(Integer.parseInt(entity.substring(1)))); }
            catch (Exception ignored) { return null; }
        }
        return null;
    }

    private static String tidy(String value) {
        if (value == null) return "";
        String text = value.replace("\r\n", "\n").replace('\r', '\n');
        text = text.replace('\u00A0', ' ');
        StringBuilder out = new StringBuilder(text.length());
        int blankLines = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                blankLines++;
                if (blankLines > 2) continue;
            } else if (c != ' ' && c != '\t') {
                blankLines = 0;
            }
            if (c == '\t' && out.length() > 0 && out.charAt(out.length() - 1) == '\n') continue;
            out.append(c);
        }
        String trimmed = out.toString().trim();
        return trimmed;
    }

    private static String limit(String text) {
        if (text == null) return "";
        if (text.length() <= MAX_TEXT_CHARS) return text;
        return text.substring(0, MAX_TEXT_CHARS) + "\n\n… (preview truncated)";
    }

    /** True when the extension is one of the text-like formats handled by {@link MarkdownRenderer} / CSV. */
    public static boolean isMarkdown(String filename) {
        String ext = FileTypeUtils.extension(filename == null ? "" : filename).toLowerCase(Locale.US);
        return "md".equals(ext) || "markdown".equals(ext);
    }
}
