package dev.nmaeda.nx1camera;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DevelopTest {
    @Test
    public void rotateAndDevelopNv21Clockwise_matchesSeparateProcessing() {
        byte[] nv21 = new byte[72];
        for (int i = 0; i < nv21.length; i++) {
            nv21[i] = (byte) ((i * 37 + 11) & 0xff);
        }

        byte[] fused = Nv21Processor.rotateAndDevelopNv21Clockwise(
                nv21.clone(), 8, 6);
        byte[] separate = Nv21Processor.developNv21(
                Nv21Processor.rotateNv21Clockwise(nv21.clone(), 8, 6), 6, 8);

        assertArrayEquals(separate, fused);
    }

    @Test
    public void rotateNv21Clockwise_rotatesLuminanceAndChroma() {
        // 幅4・高さ2のNV21。Y=0..7、クロマは2つのVUペア。
        byte[] nv21 = new byte[]{
                0, 1, 2, 3,
                4, 5, 6, 7,
                8, 9, 10, 11
        };

        byte[] rotated = Nv21Processor.rotateNv21Clockwise(nv21, 4, 2);

        assertEquals(12, rotated.length);
        assertArrayEquals(new byte[]{
                4, 0,
                5, 1,
                6, 2,
                7, 3,
                8, 9, 10, 11
        }, rotated);
    }

    @Test
    public void developNv21_raisesLuminanceAndWarmsChroma() {
        // 幅4・高さ2の単色NV21。Y=27、V=160、U=100。
        byte[] nv21 = new byte[12];
        for (int i = 0; i < 8; i++) {
            nv21[i] = 27;
        }
        for (int i = 8; i < nv21.length; i += 2) {
            nv21[i] = (byte) 160;
            nv21[i + 1] = (byte) 100;
        }

        byte[] developed = Nv21Processor.developNv21(nv21.clone(), 4, 2);

        // LUT: x=min(1, 27/255*1.3)=0.137647...、
        // sqrt(x)=0.411596...、smoothstep混合後、round(x*255)=111。
        // 周辺減光と固定シードの粒状感を含めても、入力27より大きくなる。
        for (int i = 0; i < 8; i++) {
            int y = developed[i] & 0xff;
            assertTrue("Yが入力値より持ち上がっていません: " + y, y > 27);
            assertTrue("Yが0..255の範囲外です: " + y,
                    y >= 0 && y <= 255);
        }

        // V: round((160-128)*1.18)+4+128=170、U: round((100-128)*1.18)-3+128=92。
        for (int i = 8; i < developed.length; i += 2) {
            int v = developed[i] & 0xff;
            int u = developed[i + 1] & 0xff;
            assertEquals(170, v);
            assertEquals(92, u);
            assertTrue(v > 160);
            assertTrue(u < 100);
        }
    }
}
