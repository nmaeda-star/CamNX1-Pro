package dev.nmaeda.nx1camera;

import java.io.File;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class DiagnosticLogTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void capsLegacyAndNewLogs() throws Exception {
        File file = tmp.newFile();
        java.nio.file.Files.write(file.toPath(), new byte[DiagnosticLog.LIMIT + 1]);
        assertEquals(DiagnosticLog.LIMIT, DiagnosticLog.read(file).length());
        DiagnosticLog.append(file, "new 日本語");
        assertEquals("new 日本語", DiagnosticLog.read(file));
        DiagnosticLog.append(file, "a".repeat(DiagnosticLog.LIMIT + 8));
        assertTrue(file.length() <= DiagnosticLog.LIMIT);
        assertTrue(DiagnosticLog.clear(file));
        assertFalse(file.exists());
    }
}
