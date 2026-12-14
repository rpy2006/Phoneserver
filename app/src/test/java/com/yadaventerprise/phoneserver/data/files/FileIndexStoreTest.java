package com.yadaventerprise.phoneserver.data.files;

import static org.junit.Assert.*;

import org.junit.Test;

public class FileIndexStoreTest {

    @Test
    public void kindOf_detectsCommonTypes() {
        assertEquals("image", FileIndexStore.kindOf("photo.JPG"));
        assertEquals("video", FileIndexStore.kindOf("clip.mp4"));
        assertEquals("audio", FileIndexStore.kindOf("song.mp3"));
        assertEquals("document", FileIndexStore.kindOf("report.pdf"));
        assertEquals("document", FileIndexStore.kindOf("slides.pptx"));
        assertEquals("text", FileIndexStore.kindOf("notes.txt"));
        assertEquals("text", FileIndexStore.kindOf("readme.md"));
        assertEquals("text", FileIndexStore.kindOf("data.csv"));
        assertEquals("other", FileIndexStore.kindOf("archive.bin"));
    }

    @Test
    public void contentSearchable_onlySmallText() {
        FileIndexStore.Entry text = new FileIndexStore.Entry();
        text.kind = "text";
        text.size = 1024;
        assertTrue(FileIndexStore.isContentSearchable(text));

        FileIndexStore.Entry big = new FileIndexStore.Entry();
        big.kind = "text";
        big.size = FileIndexStore.MAX_CONTENT_BYTES + 1;
        assertFalse(FileIndexStore.isContentSearchable(big));

        FileIndexStore.Entry image = new FileIndexStore.Entry();
        image.kind = "image";
        image.size = 10;
        assertFalse(FileIndexStore.isContentSearchable(image));
    }
}
