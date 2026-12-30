package dev.nmaeda.nx1camera;

/** カメラスレッド専用。単写1件分のみ保持し、異なるフレームの情報を混ぜない。 */
final class CapturePair<F, R> {
    final CaptureContext shot;
    private Long started, resultTime;
    private long imageTime;
    private F frame;
    private R result;
    private boolean received;

    CapturePair(CaptureContext shot) {
        this.shot = shot;
    }

    void started(long timestamp) {
        started = timestamp;
        discardUnrelatedFrame();
    }

    void result(Long timestamp, R value) {
        received = true;
        resultTime = timestamp;
        result = value;
        discardUnrelatedFrame();
    }

    private boolean accepts(long timestamp) {
        Long expected = started != null ? started : resultTime;
        return expected == null || expected == timestamp;
    }

    private void discardUnrelatedFrame() {
        if (frame != null && !accepts(imageTime)) frame = null;
    }

    boolean wants(long timestamp) {
        return frame == null && accepts(timestamp);
    }

    void image(long timestamp, F value) {
        if (wants(timestamp)) {
            frame = value;
            imageTime = timestamp;
        }
    }

    boolean ready() {
        return frame != null && received;
    }

    F frame() { return frame; }

    R matched() {
        return frame != null && resultTime != null && imageTime == resultTime ? result : null;
    }
}
