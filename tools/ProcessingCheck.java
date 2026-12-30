package dev.nmaeda.nx1camera;

import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;

/** Reproducible host stress test. Uses synthetic full-resolution frames only. */
public final class ProcessingCheck {
    public static void main(String[] args) {
        final int w = 5184, h = 3888;
        byte[] input = new byte[w * h * 3 / 2];
        new Random(20261230).nextBytes(input);
        int fingerprint = Arrays.hashCode(input);
        long start = System.nanoTime();
        for (int i = 0; i < 100; i++) {
            FilmRecipe recipe = FilmRecipe.PRESETS.get(i % FilmRecipe.PRESETS.size());
            byte[] direct = Nv21Processor.rotateAndDevelopNv21Clockwise(input, w, h, recipe);
            byte[] rotated = Nv21Processor.rotateNv21Clockwise(input, w, h);
            byte[] copy = Nv21Processor.developNv21(rotated, h, w, recipe);
            if (!Arrays.equals(copy, direct) || Arrays.hashCode(input) != fingerprint)
                throw new AssertionError("Output mismatch at pair " + i);
            if (i < FilmRecipe.PRESETS.size()) {
                CRC32 crc = new CRC32();
                crc.update(direct);
                System.out.printf("%s: %08x%n", recipe.name, crc.getValue());
            }
            if (i % 10 == 9) System.out.println("Matched " + (i + 1) + " pairs");
        }
        System.out.println("Elapsed (ms) " + (System.nanoTime() - start) / 1000000);
    }
}
