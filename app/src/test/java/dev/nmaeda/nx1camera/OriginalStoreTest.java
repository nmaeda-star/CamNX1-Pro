package dev.nmaeda.nx1camera;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.ZipFile;
import static org.junit.Assert.*;

public class OriginalStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private File raw() throws Exception {
        File file = tmp.newFile("IMG_123-abc.nv21");
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            out.setLength(FilmSource.SIZE);
        }
        return file;
    }

    @Test public void respectsReserveAndPendingWrites() {
        long one = FilmSource.SIZE + OriginalStore.JPEG;
        long free = one + OriginalStore.RESERVE;
        assertEquals(1, OriginalStore.remaining(free, true, 0));
        assertEquals(0, OriginalStore.remaining(free - 1, true, 0));
        assertEquals(0, OriginalStore.remaining(free, false, 1));
        assertEquals(1, OriginalStore.remaining(free + one, true, 1));
        assertEquals(0, OriginalStore.remaining(0, false, 0));
    }

    @Test public void exportKeepsOriginalAndIncludesOnlyPair() throws Exception {
        File raw = raw(), zip = tmp.newFile("out.zip");
        tmp.newFile("IMG_123-abc.json");
        tmp.newFile("other.json");
        OriginalStore.export(tmp.getRoot(), Collections.singletonList(raw.getName()), new FileOutputStream(zip));
        try (ZipFile in = new ZipFile(zip)) {
            assertEquals(2, in.size());
            assertEquals(FilmSource.SIZE, in.getEntry(raw.getName()).getSize());
            assertNotNull(in.getEntry("IMG_123-abc.json"));
        }
        assertEquals(FilmSource.SIZE, raw.length());
    }

    @Test public void deletionRejectsOtherFilesAndTraversal() throws Exception {
        File raw = raw(), json = tmp.newFile("IMG_123-abc.json"), partial = tmp.newFile("IMG_x.nv21");
        assertEquals(1, OriginalStore.delete(tmp.getRoot(), Arrays.asList(
                json.getName(), "../" + raw.getName(), partial.getName(), raw.getName())));
        assertFalse(raw.exists());
        assertTrue(json.exists());
        assertTrue(partial.exists());
    }

    @Test public void failedExportKeepsOriginal() throws Exception {
        File raw = raw();
        try {
            OriginalStore.export(tmp.getRoot(), Collections.singletonList(raw.getName()), new OutputStream() {
                @Override public void write(int b) throws IOException { throw new IOException("Full"); }
            });
            fail();
        } catch (IOException expected) { assertEquals(FilmSource.SIZE, raw.length()); }
    }
}
