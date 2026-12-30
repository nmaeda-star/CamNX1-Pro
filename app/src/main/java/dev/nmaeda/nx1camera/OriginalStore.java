package dev.nmaeda.nx1camera;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class OriginalStore {
    // Estimates only. JPEG sizes vary and other apps can write to the volume.
    static final long RESERVE = 32L << 20, JPEG = 16L << 20;
    static final String LOW = "Low storage. Free space or export originals in Camera settings.";

    static long remaining(long free, boolean yuv, int pending) {
        long available = free - RESERVE - (JPEG + FilmSource.SIZE) * pending;
        return Math.max(0, available) / (JPEG + (yuv ? FilmSource.SIZE : 0));
    }

    private static File original(File dir, String name) throws IOException {
        if (dir == null || !name.matches("IMG_[A-Za-z0-9_-]+\\.nv21"))
            throw new IOException("Invalid original.");
        File file = new File(dir, name);
        if (!file.isFile() || Files.isSymbolicLink(file.toPath()) || file.length() != FilmSource.SIZE)
            throw new IOException("Missing or incomplete original.");
        return file;
    }

    static int delete(File dir, List<String> names) {
        int removed = 0;
        for (String name : names) {
            try {
                if (original(dir, name).delete()) removed++;
            } catch (IOException | SecurityException ignored) {
                // Report the actual count, even after partial failure.
            }
        }
        return removed;
    }

    static void export(File dir, List<String> names, OutputStream out) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out, 65536))) {
            if (names.isEmpty()) throw new IOException("Nothing selected.");
            zip.setLevel(1);
            for (String name : names) {
                File raw = original(dir, name);
                add(zip, raw);
                File json = new File(dir, name.replace(".nv21", ".json"));
                if (json.isFile() && !Files.isSymbolicLink(json.toPath())) add(zip, json);
            }
        }
    }

    private static void add(ZipOutputStream zip, File file) throws IOException {
        zip.putNextEntry(new ZipEntry(file.getName()));
        long size = file.length();
        if (Files.copy(file.toPath(), zip) != size) throw new IOException("Incomplete copy.");
        zip.closeEntry();
    }
}
