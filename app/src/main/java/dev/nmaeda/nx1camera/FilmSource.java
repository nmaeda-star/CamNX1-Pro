package dev.nmaeda.nx1camera;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;

/** NX1 の保存済み NV21 はすでに縦向き。元ファイルは読み取り専用。 */
final class FilmSource {
    static final int WIDTH = 3888, HEIGHT = 5184;
    static final int SIZE = WIDTH * HEIGHT * 3 / 2;
    final int width, height;
    final byte[] bytes;

    FilmSource(int width, int height, byte[] bytes) {
        this.width = width;
        this.height = height;
        this.bytes = bytes;
    }

    static File[] originals(File dir) {
        File[] files = dir == null ? null : dir.listFiles(f -> f.isFile()
                && f.getName().startsWith("IMG_") && f.getName().endsWith(".nv21")
                && f.length() == SIZE);
        if (files == null) return new File[0];
        Arrays.sort(files, Comparator.comparing(File::getName).reversed());
        return files;
    }

    static FilmSource read(File file, int step) throws IOException {
        if (step != 1 && step != 8) throw new IllegalArgumentException("Unsupported preview scale.");
        if (file.length() != SIZE) throw new IOException("Invalid YUV file size.");
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            if (step == 1) {
                byte[] raw = new byte[SIZE];
                in.readFully(raw);
                return new FilmSource(WIDTH, HEIGHT, raw);
            }
            int w = WIDTH / step, h = HEIGHT / step;
            byte[] data = new byte[w * h * 3 / 2];
            byte[] rows = new byte[WIDTH * step];
            for (int i = 0; i < h + h / 2; i++) {
                in.readFully(rows);
                int channels = i < h ? 1 : 2;
                for (int x = 0; x < w; x += channels) {
                    data[i * w + x] = rows[x * step];
                    if (channels == 2) data[i * w + x + 1] = rows[x * step + 1];
                }
            }
            return new FilmSource(w, h, data);
        }
    }

    FilmSource thumbnail() {
        int w = 96, h = 128;
        byte[] data = new byte[w * h * 3 / 2];
        for (int y = 0; y < h + h / 2; y++) {
            int stride = y < h ? 1 : 2;
            int row = y * height / h * width;
            for (int x = 0; x < w; x += stride) {
                int pos = row + x * width / w / stride * stride;
                data[y * w + x] = bytes[pos];
                if (stride == 2) data[y * w + x + 1] = bytes[pos + 1];
            }
        }
        return new FilmSource(w, h, data);
    }
}
