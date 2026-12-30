package dev.nmaeda.nx1camera;

import android.content.Context;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Surface;

/** セッション専用。処理状態はカメラスレッドからのみ変更する。 */
final class StillCapture {
    // メモリを抑えるため現像は全セッション通して同時に1枚。投入前にCaptureSlotsで制限。
    private static final java.util.concurrent.Executor SAVER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "NX1-Save"));

    interface Listener {
        void copied(CaptureContext shot, long elapsed);
        void finished(CaptureContext shot, CaptureStorage storage, SaveReport report, long elapsed);
    }

    private final Handler worker;
    private final Context app;
    private final Listener listener;
    private CapturePair<CameraFrame, TotalCaptureResult> pending;
    private boolean closed;
    private long start;
    private final Runnable timeout = () -> finish("Timed out waiting for capture data.");

    StillCapture(Context context, Handler worker, ImageReader reader, Listener listener) {
        app = context.getApplicationContext();
        this.worker = worker;
        this.listener = listener;
        reader.setOnImageAvailableListener(this::onImage, worker);
    }

    void submit(CameraCaptureSession session, CaptureRequest request, CaptureContext shot) {
        if (!worker.post(() -> {
            if (closed) {
                SaveReport failed = new SaveReport();
                failed.warn("Camera closed before capture.");
                listener.finished(shot, new CaptureStorage(app, shot.baseName), failed, 0);
                return;
            }
            start = SystemClock.elapsedRealtime();
            pending = new CapturePair<>(shot);
            try {
                session.capture(request, new Callback(shot), worker);
                worker.postDelayed(timeout, 5000);
            } catch (Exception e) {
                finish("Could not start capture. " + e);
            }
        })) throw new IllegalStateException("Camera is closing.");
    }

    private void onImage(ImageReader reader) {
        if (closed) return;
        try (Image image = reader.acquireNextImage()) {
            if (image == null || pending == null || !pending.wants(image.getTimestamp())) return;
            pending.image(image.getTimestamp(), new CameraFrame(image));
        } catch (RuntimeException e) {
            finish("Could not read the image. " + e);
            return;
        }
        if (pending.ready()) finish(null);
    }

    private final class Callback extends CameraCaptureSession.CaptureCallback {
        private final CaptureContext shot;

        Callback(CaptureContext shot) { this.shot = shot; }

        private boolean current() { return pending != null && pending.shot == shot; }

        @Override public void onCaptureStarted(CameraCaptureSession session, CaptureRequest request,
                                               long timestamp, long frameNumber) {
            if (current()) pending.started(timestamp);
        }

        @Override public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request,
                                                 TotalCaptureResult result) {
            if (!current()) return;
            pending.result(result.get(CaptureResult.SENSOR_TIMESTAMP), result);
            if (pending.ready()) finish(null);
        }

        @Override public void onCaptureFailed(CameraCaptureSession session, CaptureRequest request,
                                              CaptureFailure failure) {
            if (current()) finish("Capture failed. Reason " + failure.getReason());
        }

        @Override public void onCaptureBufferLost(CameraCaptureSession session, CaptureRequest request,
                                                  Surface target, long frameNumber) {
            if (current()) finish("No image received.");
        }

        @Override public void onCaptureSequenceAborted(CameraCaptureSession session, int sequenceId) {
            if (current()) finish("Capture interrupted.");
        }
    }

    // Readerの解放もコピーと同じキューで直列化する。取得済みの画像は可能な限り保存。
    void close() {
        closed = true;
        finish("Camera closed during capture.");
    }

    private void finish(String reason) {
        if (pending == null) return;
        worker.removeCallbacks(timeout);
        CapturePair<CameraFrame, TotalCaptureResult> pair = pending;
        pending = null;
        long started = start;
        if (pair.frame() == null) {
            save(pair, reason, started);
            return;
        }
        // Image.close() は完了済み。Reader の寿命から独立したデータだけを渡す。
        listener.copied(pair.shot, SystemClock.elapsedRealtime() - started);
        SAVER.execute(() -> save(pair, reason, started));
    }

    private void save(CapturePair<CameraFrame, TotalCaptureResult> pair,
                      String reason, long started) {
        CaptureStorage storage = new CaptureStorage(app, pair.shot.baseName);
        SaveReport report = new SaveReport();
        try {
            if (pair.frame() != null) report = storage.save(pair.shot, pair.frame(), pair.matched());
        } catch (RuntimeException error) {
            report.warn("Image processing failed. " + error);
        }
        if (reason != null) report.warn(reason);
        listener.finished(pair.shot, storage, report, SystemClock.elapsedRealtime() - started);
    }
}
