package dev.nmaeda.nx1camera;

import java.util.Locale;

/** The interface is in English even when the device uses other plural rules. */
final class StorageText {
    private StorageText() {}

    private static String originals(int count) {
        return count + (count == 1 ? " original" : " originals");
    }

    static String summary(int count, long freeBytes) {
        long shots = OriginalStore.remaining(freeBytes, true, 0);
        return String.format(Locale.US, "%s  •  %.1f MB\n%.2f GB free  •  ~%d JPEG + YUV %s",
                originals(count), count * (long) FilmSource.SIZE / 1e6, freeBytes / 1e9,
                shots, shots == 1 ? "shot" : "shots");
    }

    static String confirm(int count) {
        return "Delete " + originals(count) + "?";
    }

    static String warning(int count) {
        String action = count == 1
                ? "This permanently removes the selected YUV file. You cannot reprocess it here again."
                : "This permanently removes the selected YUV files. You cannot reprocess them here again.";
        return action + " JPEGs and metadata are kept. Check your exported ZIP first.";
    }

    static String deleted(int removed, int total) {
        if (removed == total) return "Deleted " + originals(total) + ".";
        if (removed == 0) return total == 1
                ? "Could not delete the original." : "Could not delete any originals.";
        return "Deleted " + removed + " of " + originals(total) + ".";
    }

    static String exported(int count) {
        return "Exported " + originals(count) + ". Check the ZIP before deleting.";
    }
}
