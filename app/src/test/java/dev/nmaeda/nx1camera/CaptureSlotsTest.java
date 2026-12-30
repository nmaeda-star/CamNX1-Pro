package dev.nmaeda.nx1camera;

import org.junit.Test;
import static org.junit.Assert.*;

public class CaptureSlotsTest {
    @Test public void onlyOneExtraShotDuringSave() {
        CaptureSlots slots = new CaptureSlots(256L << 20);
        assertTrue(slots.reserve(1));
        assertFalse(slots.reserve(1));
        assertTrue(slots.reserve(2));
        assertFalse(slots.reserve(3));
        slots.release(1);
        slots.release(1);
        assertEquals(1, slots.count());
        assertTrue(slots.reserve(3));
        assertTrue(slots.full());
        slots.release(3);
        slots.release(2);
        assertEquals(0, slots.count());
    }

    @Test public void smallerHeapStaysSingleShot() {
        CaptureSlots slots = new CaptureSlots(128L << 20);
        assertTrue(slots.reserve(1));
        assertFalse(slots.reserve(2));
        slots.release(1);
        assertTrue(slots.reserve(2));
    }

    @Test public void lateSaveNotifiesOnlyCurrentScreen() {
        CaptureSlots slots = new CaptureSlots(256L << 20);
        Runnable old = () -> fail("old screen");
        slots.observe(old);
        slots.reserve(1);
        slots.reserve(2);
        int[] notifications = {0};
        slots.observe(() -> notifications[0]++);
        slots.detach(old);
        slots.release(1);
        assertEquals(1, notifications[0]);
        assertFalse(slots.full());
    }
}
