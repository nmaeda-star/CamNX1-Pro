package dev.nmaeda.nx1camera;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/** 1回のシャッター操作と、その全出力で共有する不変の設定。 */
final class CaptureContext {
    private static final java.util.concurrent.atomic.AtomicLong NEXT =
            new java.util.concurrent.atomic.AtomicLong();
    final long order = NEXT.incrementAndGet();
    final long startedMillis;
    final String baseName;
    final Settings settings;

    CaptureContext(long startedMillis, Settings settings) {
        this.startedMillis = startedMillis;
        this.settings = settings;
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
                .format(new Date(startedMillis));
        baseName = "IMG_" + timestamp + "_" + UUID.randomUUID();
    }

    static final class Settings {
        final boolean manual, focusLocked, flat, develop, saveYuv;
        final long exposureNs;
        final int iso, evSteps, wb;
        final float distance;
        final FilmRecipe recipe;

        Settings(boolean manual, long exposureNs, int iso, int evSteps, int wb,
                 boolean focusLocked, float distance, boolean flat, boolean develop,
                 boolean saveYuv) {
            this(manual, exposureNs, iso, evSteps, wb, focusLocked, distance, flat, develop,
                    saveYuv, FilmRecipe.ORIGINAL);
        }

        Settings(boolean manual, long exposureNs, int iso, int evSteps, int wb,
                 boolean focusLocked, float distance, boolean flat, boolean develop,
                 boolean saveYuv, FilmRecipe recipe) {
            this.recipe = recipe;
            this.manual = manual;
            this.exposureNs = exposureNs;
            this.iso = iso;
            this.evSteps = evSteps;
            this.wb = wb;
            this.focusLocked = focusLocked;
            this.distance = distance;
            this.flat = flat;
            this.develop = flat && develop;
            this.saveYuv = saveYuv;
        }
    }
}
