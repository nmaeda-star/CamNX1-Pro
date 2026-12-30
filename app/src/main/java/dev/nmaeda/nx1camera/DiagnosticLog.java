package dev.nmaeda.nx1camera;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

final class DiagnosticLog {
    static final int LIMIT = 96 * 1024;

    static synchronized void append(File file, String entry) throws IOException {
        byte[] bytes = entry.getBytes(StandardCharsets.UTF_8);
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            if (out.length() + bytes.length > LIMIT) out.setLength(0);
            out.seek(out.length());
            if (bytes.length <= LIMIT) out.write(bytes);
            else out.writeBytes("Oversized diagnostic entry omitted.\n");
        }
    }

    static synchronized String read(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] tail = new byte[(int) Math.min(LIMIT, in.length())];
            in.seek(in.length() - tail.length);
            in.readFully(tail);
            return new String(tail, StandardCharsets.UTF_8);
        }
    }

    static synchronized boolean clear(File file) { return file.delete() || !file.exists(); }
}
