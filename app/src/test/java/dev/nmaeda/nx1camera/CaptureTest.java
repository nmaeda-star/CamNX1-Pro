package dev.nmaeda.nx1camera;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class CaptureTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private CaptureContext.Settings settings(boolean flat, boolean develop, boolean saveYuv) {
        return new CaptureContext.Settings(false, 10000000L, 400, -1, 1,
                false, 0f, flat, develop, saveYuv);
    }

    @Test public void simultaneousNamesStayUnique() {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            CaptureContext shot = new CaptureContext(1800000000000L, settings(true, true, true));
            assertTrue(names.add(shot.baseName));
        }
    }

    @Test public void shotKeepsItsOwnSettings() {
        CaptureContext.Settings ui = settings(true, true, true);
        CaptureContext first = new CaptureContext(10, ui);
        ui = settings(false, true, false);
        assertTrue(first.settings.develop);
        assertTrue(first.settings.saveYuv);
        assertFalse(ui.develop);
        assertFalse(ui.saveYuv);
    }

    @Test public void pairsEitherOrder() {
        for (long ts = 1; ts <= 1000; ts++) {
            for (boolean imageFirst : new boolean[]{true, false}) {
                CapturePair<String, Long> pair = new CapturePair<>(new CaptureContext(
                        ts, settings(true, true, false)));
                if (imageFirst) pair.image(ts, "nv21");
                assertFalse(pair.ready());
                pair.result(ts, ts);
                if (!imageFirst) pair.image(ts, "nv21");
                assertTrue(pair.ready());
                assertEquals(Long.valueOf(ts), pair.matched());
                assertFalse(pair.wants(ts));
            }
        }
    }

    @Test public void rejectsOldFrameAndMismatchedMetadata() {
        CapturePair<String, String> pair = new CapturePair<>(new CaptureContext(
                1L, settings(true, false, true)));
        pair.image(1, "stale");
        pair.started(2);
        assertNull(pair.frame());
        pair.image(2, "new");
        pair.result(1L, "old metadata");
        assertEquals("new", pair.frame());
        assertNull(pair.matched());
    }

    @Test public void missingTimestampPreservesFrameOnly() {
        CapturePair<String, String> pair = new CapturePair<>(new CaptureContext(
                1L, settings(true, true, false)));
        pair.result(null, "no timestamp");
        pair.image(1, "nv21");
        assertTrue(pair.ready());
        assertNull(pair.matched());
        assertEquals("nv21", pair.frame());
    }

    @Test public void refusesOverwriteAndReportsPartialFailure() throws Exception {
        File file = new File(temp.getRoot(), "shot.nv21");
        SaveReport.writeNew(file, out -> out.write(1));
        SaveReport report = new SaveReport();
        report.attempt("YUV", () -> SaveReport.writeNew(file, out -> out.write(2)));
        report.attempt("JPEG", () -> {});
        report.attempt("JSON", () -> { throw new IOException("disk full"); });
        assertFalse(report.complete());
        assertTrue(report.message().contains("JPEG saved"));
        assertTrue(report.message().contains("YUV save failed"));
        assertTrue(report.message().contains("JSON save failed"));
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(file.toPath()));
    }

    @Test public void failedWriteRemovesOnlyItsPartialFile() {
        File file = new File(temp.getRoot(), "shot.json");
        assertThrows(IOException.class, () -> SaveReport.writeNew(file, out -> {
            out.write(42);
            throw new IOException("disk full");
        }));
        assertFalse(file.exists());
    }

    @Test public void copiesSeparateStridedPlanesIncludingLastU() {
        byte[] vu = new byte[8];
        ByteBuffer v = ByteBuffer.wrap(new byte[]{0,1,0,3,0,0,5,0,7});
        v.position(1);
        ByteBuffer u = ByteBuffer.wrap(new byte[]{2,0,4,0,0,6,0,8});
        Nv21Processor.copyPlane(v, 5, 2, 2, 2, vu, 0, 2);
        Nv21Processor.copyPlane(u, 5, 2, 2, 2, vu, 1, 2);
        assertArrayEquals(new byte[]{1,2,3,4,5,6,7,8}, vu);
        assertEquals(1, v.position());
    }
}
