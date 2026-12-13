package com.yadaventerprise.phoneserver.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

import com.yadaventerprise.phoneserver.util.FileTypeUtils.Kind;
import org.junit.Test;

public class FileTypeUtilsTest {

    @Test
    public void classifiesPreviewKinds() {
        assertEquals(Kind.IMAGE, FileTypeUtils.classify("Photo.JPG"));
        assertEquals(Kind.VIDEO, FileTypeUtils.classify("clip.mp4"));
        assertEquals(Kind.AUDIO, FileTypeUtils.classify("song.flac"));
        assertEquals(Kind.TEXT, FileTypeUtils.classify("notes.txt"));
        assertEquals(Kind.MARKDOWN, FileTypeUtils.classify("README.md"));
        assertEquals(Kind.MARKDOWN, FileTypeUtils.classify("guide.markdown"));
        assertEquals(Kind.CSV, FileTypeUtils.classify("export.csv"));
        assertEquals(Kind.CSV, FileTypeUtils.classify("data.tsv"));
        assertEquals(Kind.DOCUMENT, FileTypeUtils.classify("report.docx"));
        assertEquals(Kind.DOCUMENT, FileTypeUtils.classify("book.epub"));
        assertEquals(Kind.PDF, FileTypeUtils.classify("paper.pdf"));
        assertEquals(Kind.OTHER, FileTypeUtils.classify("archive.zip"));
        assertEquals(Kind.OTHER, FileTypeUtils.classify("noextension"));
        assertEquals(Kind.OTHER, FileTypeUtils.classify("trailing."));
    }

    @Test
    public void textEditableCoversRichTextFormatsButNotDocuments() {
        assertTrue(FileTypeUtils.isTextEditable("notes.txt"));
        assertTrue(FileTypeUtils.isTextEditable("README.md"));
        assertTrue(FileTypeUtils.isTextEditable("data.csv"));
        assertFalse(FileTypeUtils.isTextEditable("report.docx"));
        assertFalse(FileTypeUtils.isTextEditable("photo.png"));
    }

    @Test
    public void extensionIsLowercaseAndIgnoresDotsInFolders() {
        assertEquals("png", FileTypeUtils.extension("a.b/Photo.PNG"));
        assertEquals("", FileTypeUtils.extension("folder.name/file"));
    }
}
