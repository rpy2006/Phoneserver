package com.yadaventerprise.phoneserver.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Small, dependency-free line diff used by the version history screen.
 *
 * The diff is intentionally conservative: very large inputs are truncated, and
 * when both sides contain many changed lines the middle section is shown as a
 * delete block followed by an insert block rather than running an expensive
 * quadratic comparison. Nothing here writes files or touches the network.
 */
public final class LineDiff {

    public static final int TYPE_EQUAL = 0;
    public static final int TYPE_INSERT = 1;
    public static final int TYPE_DELETE = 2;

    /** Maximum lines read from each side; extra lines are dropped. */
    public static final int MAX_LINES = 2000;
    /** Maximum characters kept per line. */
    public static final int MAX_LINE_CHARS = 400;
    /** Upper bound for the quadratic table used in the changed middle block. */
    private static final long MAX_MATRIX_CELLS = 250_000L;

    public static final class Line {
        public final int type;
        public final String text;
        public final int oldLine;
        public final int newLine;

        Line(int type, String text, int oldLine, int newLine) {
            this.type = type;
            this.text = text;
            this.oldLine = oldLine;
            this.newLine = newLine;
        }
    }

    private LineDiff() {
    }

    public static List<Line> diff(String oldText, String newText) {
        List<String> a = split(oldText);
        List<String> b = split(newText);

        int prefix = 0;
        int maxPrefix = Math.min(a.size(), b.size());
        while (prefix < maxPrefix && a.get(prefix).equals(b.get(prefix))) prefix++;

        int suffix = 0;
        int maxSuffix = Math.min(a.size() - prefix, b.size() - prefix);
        while (suffix < maxSuffix
                && a.get(a.size() - 1 - suffix).equals(b.get(b.size() - 1 - suffix))) suffix++;

        List<Line> out = new ArrayList<Line>();
        for (int i = 0; i < prefix; i++) out.add(new Line(TYPE_EQUAL, a.get(i), i + 1, i + 1));

        List<String> aMid = a.subList(prefix, a.size() - suffix);
        List<String> bMid = b.subList(prefix, b.size() - suffix);
        appendMiddle(out, aMid, bMid, prefix);

        for (int i = 0; i < suffix; i++) {
            int oldIndex = a.size() - suffix + i;
            int newIndex = b.size() - suffix + i;
            out.add(new Line(TYPE_EQUAL, a.get(oldIndex), oldIndex + 1, newIndex + 1));
        }
        return out;
    }

    /** Number of added and removed lines, in that order. */
    public static int[] summary(List<Line> lines) {
        int added = 0;
        int removed = 0;
        for (Line line : lines) {
            if (line.type == TYPE_INSERT) added++;
            else if (line.type == TYPE_DELETE) removed++;
        }
        return new int[]{added, removed};
    }

    private static void appendMiddle(List<Line> out, List<String> a, List<String> b, int offset) {
        int n = a.size();
        int m = b.size();
        if (n == 0 && m == 0) return;
        if (n == 0) {
            for (int j = 0; j < m; j++) out.add(new Line(TYPE_INSERT, b.get(j), -1, offset + j + 1));
            return;
        }
        if (m == 0) {
            for (int i = 0; i < n; i++) out.add(new Line(TYPE_DELETE, a.get(i), offset + i + 1, -1));
            return;
        }
        if ((long) n * (long) m > MAX_MATRIX_CELLS) {
            for (int i = 0; i < n; i++) out.add(new Line(TYPE_DELETE, a.get(i), offset + i + 1, -1));
            for (int j = 0; j < m; j++) out.add(new Line(TYPE_INSERT, b.get(j), -1, offset + j + 1));
            return;
        }

        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(i).equals(b.get(j))
                        ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (a.get(i).equals(b.get(j))) {
                out.add(new Line(TYPE_EQUAL, a.get(i), offset + i + 1, offset + j + 1));
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                out.add(new Line(TYPE_DELETE, a.get(i), offset + i + 1, -1));
                i++;
            } else {
                out.add(new Line(TYPE_INSERT, b.get(j), -1, offset + j + 1));
                j++;
            }
        }
        while (i < n) { out.add(new Line(TYPE_DELETE, a.get(i), offset + i + 1, -1)); i++; }
        while (j < m) { out.add(new Line(TYPE_INSERT, b.get(j), -1, offset + j + 1)); j++; }
    }

    private static List<String> split(String text) {
        List<String> lines = new ArrayList<String>();
        if (text == null || text.isEmpty()) return lines;
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        int start = 0;
        int length = normalized.length();
        while (start <= length && lines.size() < MAX_LINES) {
            int end = normalized.indexOf('\n', start);
            String line;
            if (end < 0) {
                line = normalized.substring(start);
                start = length + 1;
            } else {
                line = normalized.substring(start, end);
                start = end + 1;
            }
            lines.add(trim(line));
            if (end < 0) break;
        }
        // A single trailing newline is a formatting convention, not a content
        // change, so it should not show up as an extra empty line.
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()
                && normalized.endsWith("\n")) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    private static String trim(String line) {
        if (line.length() <= MAX_LINE_CHARS) return line;
        return line.substring(0, MAX_LINE_CHARS) + "…";
    }
}
