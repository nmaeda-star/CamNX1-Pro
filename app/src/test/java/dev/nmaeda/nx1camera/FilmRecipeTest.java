package dev.nmaeda.nx1camera;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.nmaeda.nx1camera.FilmRecipe.Param.*;

public class FilmRecipeTest {
    @Test public void originalMatchesLegacyOutput() {
        // 5c9d4d5 の独立した2経路で生成した参照値。階調だけでなく粒状感と色差も含む。
        byte[] raw = new byte[64 * 48 * 3 / 2];
        new Random(20261230).nextBytes(raw);
        assertEquals(662426999, java.util.Arrays.hashCode(
                Nv21Processor.developNv21(raw.clone(), 64, 48, FilmRecipe.ORIGINAL)));
        assertEquals(186894778, java.util.Arrays.hashCode(
                Nv21Processor.rotateAndDevelopNv21Clockwise(raw, 64, 48, FilmRecipe.ORIGINAL)));
    }

    @Test public void immutableSettings() {
        FilmRecipe r = FilmRecipe.ORIGINAL;
        CaptureContext.Settings shot = new CaptureContext.Settings(false, 0, 0, 0, 0,
                false, 0, true, true, false, r);
        r = r.with(GRAIN, 0).named("夜");
        assertEquals(3, shot.recipe.get(GRAIN));
        assertEquals("NX1 Original", shot.recipe.name);
        assertFalse(r.sameLook(shot.recipe));
    }

    @Test public void validateRangesAndNames() {
        for (FilmRecipe.Param p : values()) {
            assertThrows(IllegalArgumentException.class, () -> FilmRecipe.ORIGINAL.with(p, p.min - 1));
            assertThrows(IllegalArgumentException.class, () -> FilmRecipe.ORIGINAL.with(p, p.max + 1));
        }
        for (String name : new String[]{" ", "a\nb\nc", "x\u202ey", "01234567890123456789012345678901234567890"}) {
            assertThrows(IllegalArgumentException.class, () -> FilmRecipe.ORIGINAL.named(name));
        }
    }

    @Test public void eachParameterAffectsPixels() {
        byte[] frame = new byte[48 * 32 * 3 / 2];
        new Random(5).nextBytes(frame);
        for (FilmRecipe.Param p : values()) {
            assertFalse(java.util.Arrays.equals(
                    Nv21Processor.developNv21(frame.clone(), 48, 32, FilmRecipe.ORIGINAL.with(p, p.min)),
                    Nv21Processor.developNv21(frame.clone(), 48, 32, FilmRecipe.ORIGINAL.with(p, p.max))));
        }
    }

    @Test public void presetsMatchRotatedPath() {
        byte[] frame = new byte[48 * 32 * 3 / 2];
        new Random(3).nextBytes(frame);
        for (FilmRecipe r : FilmRecipe.PRESETS) {
            byte[] rotated = Nv21Processor.rotateNv21Clockwise(frame, 48, 32);
            assertArrayEquals(Nv21Processor.developNv21(rotated, 32, 48, r),
                    Nv21Processor.rotateAndDevelopNv21Clockwise(frame, 48, 32, r));
        }
    }

    @Test public void extremeToneCurvesAreMonotone() {
        for (int mask = 0; mask < 16; mask++) {
            FilmRecipe r = FilmRecipe.ORIGINAL;
            for (FilmRecipe.Param p : new FilmRecipe.Param[]{BRIGHTNESS, CONTRAST, HIGHLIGHTS, SHADOWS}) {
                r = r.with(p, (mask & (1 << p.ordinal())) == 0 ? p.min : p.max);
            }
            int[] y = new FilmRecipe.Tables(r).y;
            for (int i = 1; i < 256; i++) assertTrue(y[i] >= y[i - 1]);
        }
    }
}
