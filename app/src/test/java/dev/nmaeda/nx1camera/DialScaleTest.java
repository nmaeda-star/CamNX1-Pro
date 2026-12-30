package dev.nmaeda.nx1camera;

import org.junit.Test;

import static org.junit.Assert.*;

public class DialScaleTest {
    @Test public void allValuesHaveLabelsAndDefaults() {
        for (DialScale scale : DialScale.values()) {
            assertTrue(scale.initial() >= 0 && scale.initial() <= scale.max());
            for (int i = 0; i <= scale.max(); i++) assertFalse(scale.label(i).isEmpty());
        }
        assertEquals("1/100", DialScale.SS.label(DialScale.SS.initial()));
        assertEquals("400", DialScale.ISO.label(DialScale.ISO.initial()));
        assertEquals("AWB", DialScale.WB.label(0));
        assertEquals("-2.0", DialScale.EV.label(0));
        assertEquals("+2.0", DialScale.EV.label(DialScale.EV.max()));
    }

    @Test public void settingsStayWithinSensorLimits() {
        assertEquals(100000, DialScale.exposure(0));
        assertEquals(400000000, DialScale.exposure(DialScale.SS.max()));
        for (int i = 1; i <= DialScale.SS.max(); i++) {
            assertTrue(DialScale.exposure(i - 1) < DialScale.exposure(i));
        }
        assertEquals(100, DialScale.sensitivity(0));
        assertEquals(2400, DialScale.sensitivity(DialScale.ISO.max()));
        for (int i = 1; i <= DialScale.ISO.max(); i++) {
            assertTrue(DialScale.sensitivity(i - 1) < DialScale.sensitivity(i));
        }
    }
}
