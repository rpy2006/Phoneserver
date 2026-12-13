package com.yadaventerprise.phoneserver.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class LineDiffTest {

    @Test
    public void identicalTextProducesOnlyEqualLines() {
        List<LineDiff.Line> lines = LineDiff.diff("alpha\nbeta", "alpha\nbeta");
        assertEquals(2, lines.size());
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(0).type);
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(1).type);
        int[] summary = LineDiff.summary(lines);
        assertEquals(0, summary[0]);
        assertEquals(0, summary[1]);
    }

    @Test
    public void insertedLineIsReportedAsAdditionWithLineNumbers() {
        List<LineDiff.Line> lines = LineDiff.diff("one\nthree", "one\ntwo\nthree");
        assertEquals(3, lines.size());
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(0).type);
        assertEquals(LineDiff.TYPE_INSERT, lines.get(1).type);
        assertEquals("two", lines.get(1).text);
        assertEquals(-1, lines.get(1).oldLine);
        assertEquals(2, lines.get(1).newLine);
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(2).type);
        assertEquals(3, lines.get(2).newLine);
        int[] summary = LineDiff.summary(lines);
        assertEquals(1, summary[0]);
        assertEquals(0, summary[1]);
    }

    @Test
    public void removedLineIsReportedAsDeletion() {
        List<LineDiff.Line> lines = LineDiff.diff("one\ntwo\nthree", "one\nthree");
        assertEquals(3, lines.size());
        assertEquals(LineDiff.TYPE_DELETE, lines.get(1).type);
        assertEquals("two", lines.get(1).text);
        assertEquals(2, lines.get(1).oldLine);
        int[] summary = LineDiff.summary(lines);
        assertEquals(0, summary[0]);
        assertEquals(1, summary[1]);
    }

    @Test
    public void changedLineIsDeleteThenInsert() {
        List<LineDiff.Line> lines = LineDiff.diff("same\nold\nend", "same\nnew\nend");
        assertEquals(4, lines.size());
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(0).type);
        assertEquals(LineDiff.TYPE_DELETE, lines.get(1).type);
        assertEquals("old", lines.get(1).text);
        assertEquals(LineDiff.TYPE_INSERT, lines.get(2).type);
        assertEquals("new", lines.get(2).text);
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(3).type);
    }

    @Test
    public void commonPrefixAndSuffixAreNotDuplicated() {
        List<LineDiff.Line> lines = LineDiff.diff(
                "head\na\nb\nc\ntail", "head\na\nx\nc\ntail");
        // The middle b -> x is the only change, everything else stays equal.
        assertEquals(6, lines.size());
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(0).type);
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(1).type);
        assertEquals(LineDiff.TYPE_DELETE, lines.get(2).type);
        assertEquals(LineDiff.TYPE_INSERT, lines.get(3).type);
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(4).type);
        assertEquals("tail", lines.get(5).text);
    }

    @Test
    public void trailingNewlineDoesNotCreatePhantomChange() {
        List<LineDiff.Line> lines = LineDiff.diff("a\nb\n", "a\nb");
        assertEquals(2, lines.size());
        int[] summary = LineDiff.summary(lines);
        assertEquals(0, summary[0]);
        assertEquals(0, summary[1]);
    }

    @Test
    public void crlfAndCrAreNormalized() {
        List<LineDiff.Line> lines = LineDiff.diff("a\r\nb", "a\rb");
        assertEquals(2, lines.size());
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(0).type);
        assertEquals(LineDiff.TYPE_EQUAL, lines.get(1).type);
    }

    @Test
    public void emptySidesAreHandled() {
        assertEquals(0, LineDiff.diff(null, "").size());
        assertEquals(0, LineDiff.diff("", null).size());

        List<LineDiff.Line> onlyInsert = LineDiff.diff("", "a\nb");
        assertEquals(2, onlyInsert.size());
        assertEquals(LineDiff.TYPE_INSERT, onlyInsert.get(0).type);

        List<LineDiff.Line> onlyDelete = LineDiff.diff("a\nb", "");
        assertEquals(2, onlyDelete.size());
        assertEquals(LineDiff.TYPE_DELETE, onlyDelete.get(0).type);
    }

    @Test
    public void veryDifferentLargeInputsStayBoundedAndComplete() {
        StringBuilder left = new StringBuilder();
        StringBuilder right = new StringBuilder();
        for (int i = 0; i < 1200; i++) {
            left.append("left ").append(i).append('\n');
            right.append("right ").append(i).append('\n');
        }
        List<LineDiff.Line> lines = LineDiff.diff(left.toString(), right.toString());
        int[] summary = LineDiff.summary(lines);
        assertEquals(1200, summary[0]);
        assertEquals(1200, summary[1]);
        assertTrue(lines.size() <= 2400);
    }

    @Test
    public void longLinesAreTruncated() {
        StringBuilder longLine = new StringBuilder();
        for (int i = 0; i < LineDiff.MAX_LINE_CHARS + 50; i++) longLine.append('x');
        List<LineDiff.Line> lines = LineDiff.diff(longLine.toString(), "short");
        assertEquals(2, lines.size());
        assertEquals(LineDiff.TYPE_DELETE, lines.get(0).type);
        assertTrue(lines.get(0).text.length() <= LineDiff.MAX_LINE_CHARS + 1);
        assertFalse(lines.get(0).text.equals(longLine.toString()));
    }
}
