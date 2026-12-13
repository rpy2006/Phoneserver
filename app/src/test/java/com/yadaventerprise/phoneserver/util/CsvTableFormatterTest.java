package com.yadaventerprise.phoneserver.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class CsvTableFormatterTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void alignsColumnsAndTrimsTrailingPadding() {
        String table = CsvTableFormatter.format("name,city\nAda,London\nGrace,New York\n", ',');
        String[] lines = table.split("\n");
        assertEquals(3, lines.length);
        assertTrue(lines[0].startsWith("name "));
        assertTrue(lines[0].endsWith("city"));
        assertTrue(lines[1].contains("Ada"));
        assertTrue(lines[1].contains("London"));
        assertTrue(lines[2].contains("Grace"));
        assertTrue(lines[2].contains("New York"));
        // no trailing spaces on any rendered row
        for (String line : lines) assertEquals(line, line.replaceAll("\\s+$", ""));
    }

    @Test
    public void handlesQuotedFieldsWithCommasAndNewlines() {
        String table = CsvTableFormatter.format("a,\"b, still b\",\"line1\nline2\"\n", ',');
        assertTrue(table.contains("b, still b"));
        assertTrue(table.contains("a"));
        // embedded newline becomes a single-line cell so the table stays aligned
        assertTrue(table.contains("line1 line2"));
    }

    @Test
    public void supportsTabSeparatedValues() throws Exception {
        File file = new File(tmp.getRoot(), "data.tsv");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("first\tsecond\n1\t2\n".getBytes(StandardCharsets.UTF_8));
        }
        String table = CsvTableFormatter.format(file, true);
        assertTrue(table.contains("first"));
        assertTrue(table.contains("second"));
        assertTrue(table.contains("1"));
        assertTrue(table.contains("2"));
    }

    @Test
    public void reportsEmptyInput() {
        assertEquals("(empty table)", CsvTableFormatter.format("", ','));
        assertEquals("(empty table)", CsvTableFormatter.format("\n\n", ','));
    }

    @Test
    public void capsColumnCount() {
        StringBuilder row = new StringBuilder();
        for (int i = 0; i < CsvTableFormatter.MAX_COLUMNS + 10; i++) {
            if (i > 0) row.append(',');
            row.append('c').append(i);
        }
        String table = CsvTableFormatter.format(row.toString(), ',');
        assertTrue(table.contains("c0"));
        assertTrue(table.contains("c" + (CsvTableFormatter.MAX_COLUMNS - 1)));
        assertTrue("columns past the cap are dropped",
                !table.contains("c" + CsvTableFormatter.MAX_COLUMNS));
    }
}
