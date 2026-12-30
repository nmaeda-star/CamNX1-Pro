package dev.nmaeda.nx1camera;

import org.junit.Test;
import static org.junit.Assert.*;

public class StorageTextTest {
    @Test public void countsShotsSeparatelyFromOriginals() {
        long one = OriginalStore.RESERVE + OriginalStore.JPEG + FilmSource.SIZE;
        assertTrue(StorageText.summary(0, one).startsWith("0 originals"));
        assertTrue(StorageText.summary(0, one).endsWith("~1 JPEG + YUV shot"));
        assertTrue(StorageText.summary(1, 0).startsWith("1 original  •  30.2 MB"));
        assertTrue(StorageText.summary(1, 0).endsWith("~0 JPEG + YUV shots"));
        assertTrue(StorageText.summary(2, 2 * one).endsWith("~2 JPEG + YUV shots"));
    }

    @Test public void singularConfirmationAndResults() {
        assertEquals("Delete 1 original?", StorageText.confirm(1));
        assertTrue(StorageText.warning(1).contains("reprocess it"));
        assertEquals("Deleted 1 original.", StorageText.deleted(1, 1));
        assertEquals("Could not delete the original.", StorageText.deleted(0, 1));
        assertEquals("Exported 1 original. Check the ZIP before deleting.", StorageText.exported(1));
    }

    @Test public void pluralConfirmationAndPartialFailure() {
        assertEquals("Delete 2 originals?", StorageText.confirm(2));
        assertTrue(StorageText.warning(2).contains("reprocess them"));
        assertEquals("Deleted 1 of 2 originals.", StorageText.deleted(1, 2));
        assertEquals("Deleted 2 originals.", StorageText.deleted(2, 2));
        assertEquals("Could not delete any originals.", StorageText.deleted(0, 2));
        assertTrue(StorageText.exported(2).startsWith("Exported 2 originals."));
    }
}
