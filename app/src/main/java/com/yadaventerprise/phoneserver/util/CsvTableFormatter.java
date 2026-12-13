package com.yadaventerprise.phoneserver.util;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Formats CSV/TSV content as a readable monospaced table for the preview screen.
 * Handles quoted fields, escaped quotes and newlines inside quotes, and bounds
 * the result so a huge export cannot exhaust memory.
 */
public final class CsvTableFormatter {

    public static final long MAX_FILE_BYTES = 2L * 1024 * 1024;
    public static final int MAX_ROWS = 500;
    public static final int MAX_COLUMNS = 30;
    private static final int MAX_CELL_CHARS = 120;
    private static final int MAX_COLUMN_WIDTH = 40;

    private CsvTableFormatter() {
    }

    public static String format(File file, boolean tabSeparated) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        if (file.length() > MAX_FILE_BYTES) throw new IOException("File is too large to preview as a table");
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_FILE_BYTES) throw new IOException("File is too large to preview as a table");
                out.write(buffer, 0, read);
            }
            String content = new String(out.toByteArray(), StandardCharsets.UTF_8);
            return format(content, tabSeparated ? '\t' : ',');
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
    }

    public static String format(String content, char delimiter) {
        if (content != null && content.startsWith("\uFEFF")) content = content.substring(1);
        List<List<String>> rows = parse(content, delimiter);
        if (rows.isEmpty()) return "(empty table)";
        boolean hasValue = false;
        for (List<String> row : rows) {
            for (String value : row) {
                if (!cell(value).isEmpty()) { hasValue = true; break; }
            }
            if (hasValue) break;
        }
        if (!hasValue) return "(empty table)";
        int columnCount = 0;
        for (List<String> row : rows) columnCount = Math.max(columnCount, row.size());
        columnCount = Math.min(columnCount, MAX_COLUMNS);
        if (columnCount == 0) return "(empty table)";

        int[] widths = new int[columnCount];
        for (List<String> row : rows) {
            for (int c = 0; c < columnCount && c < row.size(); c++) {
                widths[c] = Math.max(widths[c], cell(row.get(c)).length());
            }
        }
        for (int c = 0; c < columnCount; c++) {
            widths[c] = Math.max(1, Math.min(MAX_COLUMN_WIDTH, widths[c]));
        }

        StringBuilder out = new StringBuilder();
        for (List<String> row : rows) {
            StringBuilder line = new StringBuilder();
            for (int c = 0; c < columnCount; c++) {
                if (c > 0) line.append("  ");
                String value = c < row.size() ? cell(row.get(c)) : "";
                if (value.length() > widths[c]) value = value.substring(0, Math.max(0, widths[c] - 1)) + "…";
                line.append(value);
                for (int i = value.length(); i < widths[c]; i++) line.append(' ');
            }
            out.append(line.toString().replaceAll("\\s+$", "")).append('\n');
        }
        if (rows.size() >= MAX_ROWS) {
            out.append("\n(Showing first ").append(MAX_ROWS).append(" rows)");
        }
        return out.toString().trim();
    }

    private static String cell(String value) {
        if (value == null) return "";
        String text = value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim();
        if (text.length() > MAX_CELL_CHARS) text = text.substring(0, MAX_CELL_CHARS) + "…";
        return text;
    }

    static List<List<String>> parse(String content, char delimiter) {
        List<List<String>> rows = new ArrayList<>();
        if (content == null || content.isEmpty()) return rows;
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        int i = 0;
        while (i < content.length()) {
            char c = content.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < content.length() && content.charAt(i + 1) == '"') {
                        cell.append('"');
                        i += 2;
                        continue;
                    }
                    quoted = false;
                    i++;
                    continue;
                }
                cell.append(c);
                i++;
                continue;
            }
            if (c == '"' && cell.length() == 0) {
                quoted = true;
                i++;
                continue;
            }
            if (c == delimiter) {
                row.add(cell.toString());
                cell.setLength(0);
                i++;
                continue;
            }
            if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < content.length() && content.charAt(i + 1) == '\n') i++;
                row.add(cell.toString());
                cell.setLength(0);
                if (rows.size() < MAX_ROWS) rows.add(trimRow(row, false));
                row = new ArrayList<>();
                i++;
                continue;
            }
            cell.append(c);
            i++;
        }
        row.add(cell.toString());
        if (rows.size() < MAX_ROWS) {
            List<String> last = trimRow(row, true);
            if (!last.isEmpty()) rows.add(last);
        }
        return rows;
    }

    private static List<String> trimRow(List<String> row, boolean dropTrailingEmpty) {
        List<String> result = new ArrayList<>(row);
        if (result.size() > MAX_COLUMNS) result = new ArrayList<>(result.subList(0, MAX_COLUMNS));
        if (dropTrailingEmpty) {
            while (!result.isEmpty() && result.get(result.size() - 1).isEmpty()) result.remove(result.size() - 1);
        }
        return result;
    }
}
