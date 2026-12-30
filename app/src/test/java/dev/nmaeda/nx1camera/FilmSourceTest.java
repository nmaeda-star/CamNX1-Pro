package dev.nmaeda.nx1camera;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class FilmSourceTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void onlyCompleteFramesAndPreserveChroma() throws Exception {
        File file = folder.newFile("IMG_A.nv21");
        folder.newFile("IMG_B.nv21");
        assertThrows(IOException.class, () -> FilmSource.read(file, 8));
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            out.setLength(FilmSource.SIZE);
            out.seek(FilmSource.WIDTH * FilmSource.HEIGHT);
            out.write(new byte[]{12, 34});
        }
        assertArrayEquals(new File[]{file}, FilmSource.originals(folder.getRoot()));
        FilmSource source = FilmSource.read(file, 8);
        assertEquals(486, source.width);
        assertEquals(648, source.height);
        for (FilmSource f : new FilmSource[]{source, source.thumbnail(), FilmSource.read(file, 1)}) {
            assertEquals(12, f.bytes[f.width * f.height]);
            assertEquals(34, f.bytes[f.width * f.height + 1]);
        }
        assertEquals(FilmSource.SIZE, file.length());
    }
}
