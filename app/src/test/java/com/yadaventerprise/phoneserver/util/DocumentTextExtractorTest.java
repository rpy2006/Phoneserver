package com.yadaventerprise.phoneserver.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DocumentTextExtractorTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private File zip(String name, String[][] entries) throws IOException {
        File file = new File(tmp.getRoot(), name);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            for (String[] entry : entries) {
                out.putNextEntry(new ZipEntry(entry[0]));
                out.write(entry[1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return file;
    }

    @Test
    public void extractsDocxParagraphsTabsAndEntities() throws Exception {
        File docx = zip("note.docx", new String[][]{{
                "word/document.xml",
                "<w:document><w:body><w:p><w:r><w:t>Hello &amp; welcome</w:t></w:r>"
                        + "<w:r><w:tab/></w:r><w:r><w:t>Tabbed</w:t></w:r></w:p>"
                        + "<w:p><w:r><w:t>Second line</w:t></w:r></w:p></w:body></w:document>"
        }});
        String text = DocumentTextExtractor.extract(docx, "note.docx");
        assertTrue(text.contains("Hello & welcome"));
        assertTrue(text.contains("Tabbed"));
        assertTrue(text.contains("Second line"));
        assertTrue(text.contains("\n"));
    }

    @Test
    public void extractsXlsxSharedStringsAndNumbers() throws Exception {
        File xlsx = zip("sheet.xlsx", new String[][]{
                {"xl/sharedStrings.xml", "<sst><si><t>Name</t></si><si><t>Ada &amp; Co</t></si></sst>"},
                {"xl/worksheets/sheet1.xml", "<worksheet><sheetData>"
                        + "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c></row>"
                        + "<row r=\"2\"><c r=\"A2\"><v>42</v></c><c r=\"C2\" t=\"inlineStr\"><is><t>inline</t></is></c></row>"
                        + "</sheetData></worksheet>"}
        });
        String text = DocumentTextExtractor.extract(xlsx, "sheet.xlsx");
        assertTrue(text.contains("--- Sheet 1 ---"));
        assertTrue(text.contains("Name\tAda & Co"));
        assertTrue(text.contains("42"));
        assertTrue(text.contains("inline"));
    }

    @Test
    public void extractsPptxSlideText() throws Exception {
        File pptx = zip("deck.pptx", new String[][]{
                {"ppt/slides/slide2.xml", "<p:sld><a:p><a:r><a:t>Second slide</a:t></a:r></a:p></p:sld>"},
                {"ppt/slides/slide1.xml", "<p:sld><a:p><a:r><a:t>Title slide</a:t></a:r></a:p>"
                        + "<a:p><a:r><a:t>Body text</a:t></a:r></a:p></p:sld>"}
        });
        String text = DocumentTextExtractor.extract(pptx, "deck.pptx");
        assertTrue(text.contains("Slide 1"));
        assertTrue(text.contains("Title slide"));
        assertTrue(text.contains("Body text"));
        assertTrue(text.indexOf("Title slide") < text.indexOf("Second slide"));
    }

    @Test
    public void extractsOpenDocumentText() throws Exception {
        File odt = zip("note.odt", new String[][]{{
                "content.xml",
                "<office:document-content><text:p>Hello<text:s text:c=\"2\"/>world</text:p>"
                        + "<text:h>Heading</text:h></office:document-content>"
        }});
        String text = DocumentTextExtractor.extract(odt, "note.odt");
        assertTrue(text.contains("Hello"));
        assertTrue(text.contains("world"));
        assertTrue(text.contains("Heading"));
    }

    @Test
    public void extractsEpubPagesInNaturalOrder() throws Exception {
        File epub = zip("book.epub", new String[][]{
                {"OEBPS/chapter10.xhtml", "<html><body><p>Later</p></body></html>"},
                {"OEBPS/chapter2.xhtml", "<html><body><p>Earlier</p><script>x()</script></body></html>"},
                {"META-INF/container.xml", "<container/>"}
        });
        String text = DocumentTextExtractor.extract(epub, "book.epub");
        assertTrue(text.indexOf("Earlier") < text.indexOf("Later"));
        assertFalse("script bodies must not leak", text.contains("x()"));
    }

    @Test
    public void rejectsUnknownAndBrokenDocuments() throws Exception {
        File plain = tmp.newFile("plain.txt");
        assertThrows(IOException.class, () -> DocumentTextExtractor.extract(plain, "plain.txt"));
        File broken = new File(tmp.getRoot(), "broken.docx");
        try (FileOutputStream out = new FileOutputStream(broken)) {
            out.write("not a zip".getBytes(StandardCharsets.UTF_8));
        }
        assertThrows(IOException.class, () -> DocumentTextExtractor.extract(broken, "broken.docx"));
        assertNull(DocumentTextExtractor.formatOf("photo.png"));
        assertNotNull(DocumentTextExtractor.formatOf("report.xlsx"));
        assertTrue(DocumentTextExtractor.isSupported("book.EPUB"));
        assertTrue(DocumentTextExtractor.isMarkdown("README.MD"));
    }

    @Test
    public void decodesNumericEntities() {
        assertEquals("A&B", DocumentTextExtractor.decodeEntities("A&amp;B"));
        assertEquals("é", DocumentTextExtractor.decodeEntities("&#233;"));
        assertEquals("é", DocumentTextExtractor.decodeEntities("&#xE9;"));
        assertEquals("&bogus;", DocumentTextExtractor.decodeEntities("&bogus;"));
    }
}
