package dev.nmaeda.nx1camera;

import java.util.Locale;

enum DialScale {
    SS, ISO, EV, WB;

    private static final int[] SPEED = {10000, 8000, 6400, 5000, 4000, 3200, 2500,
            2000, 1600, 1250, 1000, 800, 640, 500, 400, 320, 250, 200, 160, 125,
            100, 80, 60, 50, 40, 30, 25, 20, 15, 13, 10, 8, 6, 5, 4, 3};
    private static final int[] SENSITIVITY = {100, 125, 160, 200, 250, 320, 400,
            500, 640, 800, 1000, 1250, 1600, 2000, 2400};
    private static final String[] LIGHT = {"AWB", "Sun", "Cloud", "Fluor.", "Bulb"};

    int max() {
        return switch (this) {
            case SS -> SPEED.length;
            case ISO -> SENSITIVITY.length - 1;
            case EV -> 8;
            case WB -> LIGHT.length - 1;
        };
    }

    int initial() {
        return switch (this) {
            case SS -> 20;
            case ISO -> 6;
            case EV -> 4;
            case WB -> 0;
        };
    }

    static long exposure(int index) {
        return index == SPEED.length ? 400000000L : Math.round(1_000_000_000d / SPEED[index]);
    }

    static int sensitivity(int index) { return SENSITIVITY[index]; }

    static String formatSpeed(long nanos) {
        if (nanos <= 0) return "—";
        if (nanos >= 250000000L) return String.format(Locale.US, "%.2fs", nanos / 1e9);
        return "1/" + Math.round(1e9 / nanos);
    }

    String label(int index) {
        return switch (this) {
            case SS -> formatSpeed(exposure(index));
            case ISO -> Integer.toString(sensitivity(index));
            case EV -> index == 4 ? "0" : String.format(Locale.US, "%+.1f", (index - 4) / 2.0);
            case WB -> LIGHT[index];
        };
    }
}
