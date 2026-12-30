package dev.nmaeda.nx1camera;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** 名前と現像値のスナップショット。明るさのみ内部では 0.1 EV 刻み。 */
final class FilmRecipe {
    enum Param {
        BRIGHTNESS("Brightness", -20, 20), CONTRAST("Contrast", -5, 5),
        HIGHLIGHTS("Highlights", -5, 5), SHADOWS("Shadows", -5, 5),
        SATURATION("Saturation", -5, 5), WARMTH("Warmth", -5, 5),
        GRAIN("Grain", 0, 10), VIGNETTE("Vignette", 0, 10);

        final String label;
        final int min, max;
        Param(String label, int min, int max) {
            this.label = label;
            this.min = min;
            this.max = max;
        }

        String key() { return name().toLowerCase(Locale.US); }

        String display(int value) {
            if (this == BRIGHTNESS) return String.format(Locale.US, "%+.1f", value / 10.0);
            return min < 0 && value > 0 ? "+" + value : Integer.toString(value);
        }
    }

    static final FilmRecipe ORIGINAL = new FilmRecipe("NX1 Original", 0, 0, 0, 0, 0, 0, 3, 2);
    static final List<FilmRecipe> PRESETS = Collections.unmodifiableList(Arrays.asList(
            ORIGINAL,
            new FilmRecipe("Heritage", -2, 2, -3, -1, 1, 1, 4, 4),
            new FilmRecipe("Natural", 0, -1, -2, 1, -1, -1, 0, 0),
            new FilmRecipe("Portrait", 2, -2, -3, 2, -1, 1, 1, 1),
            new FilmRecipe("Vivid", 0, 2, -1, 0, 3, 0, 1, 2)));

    final String name;
    private final int[] values;

    FilmRecipe(String name, int... values) {
        this.name = name.trim();
        if (this.name.isEmpty() || this.name.length() > 40 ||
                name.matches("(?s).*[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}].*")) {
            throw new IllegalArgumentException("Use a single line of 1 to 40 characters.");
        }
        if (values.length != Param.values().length) throw new IllegalArgumentException("Incorrect number of adjustments.");
        this.values = values.clone();
        for (Param p : Param.values()) {
            if (get(p) < p.min || get(p) > p.max) {
                throw new IllegalArgumentException(p.label + " is out of range.");
            }
        }
    }

    int get(Param p) { return values[p.ordinal()]; }
    FilmRecipe with(Param p, int value) {
        int[] copy = values.clone();
        copy[p.ordinal()] = value;
        return new FilmRecipe(name, copy);
    }
    FilmRecipe named(String newName) { return new FilmRecipe(newName, values); }
    boolean sameLook(FilmRecipe other) { return Arrays.equals(values, other.values); }

    /** 画素ごとの分岐を増やさず、撮影・プレビュー・再現像に同じ変換表を使う。 */
    static final class Tables {
        final int[] y = new int[256], v = new int[256], u = new int[256];
        final float[] falloff = new float[1025];
        final float grain;

        Tables(FilmRecipe recipe) {
            double exposure = 1.3 * Math.pow(2, recipe.get(Param.BRIGHTNESS) / 10.0);
            double contrast = recipe.get(Param.CONTRAST) * .16;
            double highlights = recipe.get(Param.HIGHLIGHTS) * .06;
            double shadows = recipe.get(Param.SHADOWS) * .15;
            double saturation = 1.18 + recipe.get(Param.SATURATION) * .14;
            int warmth = recipe.get(Param.WARMTH) * 3;
            grain = recipe.get(Param.GRAIN);
            for (int i = 0; i < 256; i++) {
                double x = i / 255.0 * exposure;
                // マイナス補正はクリップ前に肩を作り、明部の入力差を残す。
                if (highlights < 0) {
                    double knee = 1 + highlights * 2;
                    if (x > knee) {
                        double d = x - knee;
                        x = knee + d / (1 + d / (1 - knee));
                    }
                } else {
                    x += highlights * x * x;
                }
                x = Math.pow(Math.min(1, x), .5);
                x = x * x * (3 - 2 * x) * .35 + x * .65;
                x += shadows * x * (1 - x) * (1 - x);
                x += contrast * x * (1 - x) * (2 * x - 1);
                y[i] = clamp((int) Math.round(x * 255));
                int chroma = 128 + (int) Math.round((i - 128) * saturation);
                v[i] = clamp(chroma + 4 + warmth);
                u[i] = clamp(chroma - 3 - warmth);
            }
            float strength = .06f * recipe.get(Param.VIGNETTE);
            for (int i = 0; i <= 1024; i++) {
                float r2 = i / 1024f * 2f;
                float radius = (float) Math.sqrt(r2) - .6f;
                falloff[i] = r2 <= .36f ? 1f : 1f - strength * radius * radius;
            }
        }

        private static int clamp(int value) { return Math.max(0, Math.min(255, value)); }
    }
}
