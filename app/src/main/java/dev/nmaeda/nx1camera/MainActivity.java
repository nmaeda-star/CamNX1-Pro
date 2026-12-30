package dev.nmaeda.nx1camera;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.camera2.params.TonemapCurve;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity implements TextureView.SurfaceTextureListener {
    private static final int REQUEST_CAMERA_PERMISSION = 100;
    private CameraUi ui;
    private CaptureStorage lastPhoto;
    private long lastPhotoOrder;

    private TextureView textureView;
    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private CameraManager cameraManager;
    private String cameraId;
    private Size previewSize;
    private Rect activeArray;
    private MeteringRectangle afRegion;
    private Object focusTag;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private CaptureRequest.Builder previewRequestBuilder;
    private Surface previewSurface;
    private ImageReader previewReader;
    private ImageReader stillReader;
    private final Handler main = new Handler(android.os.Looper.getMainLooper());
    private int generation;
    private boolean opening;
    private static final CaptureSlots slots = new CaptureSlots(Runtime.getRuntime().maxMemory());
    private final Runnable slotChanged = this::updateShutter;
    private CaptureContext activeShot;
    private StillCapture stillCapture;
    private String deferredMessage;

    private final CameraCaptureSession.CaptureCallback previewCaptureCallback =
            new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession session,
                                               CaptureRequest request,
                                               TotalCaptureResult result) {
                    if (session != captureSession || request.getTag() != focusTag) return;
                    ui.reading(result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                            result.get(CaptureResult.SENSOR_SENSITIVITY),
                            result.get(CaptureResult.LENS_FOCUS_DISTANCE),
                            result.get(CaptureResult.CONTROL_AF_STATE));
                }
            };

    private static boolean installed;
    private boolean surfaceReady;
    private boolean resumed;
    private boolean guiding, incompatible;
    private CameraHelp help;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        installCrashLog(getApplicationContext());
        logStep("onCreate started");
        createUi();
        help = new CameraHelp(this);
        guiding = !getPreferences(MODE_PRIVATE).getBoolean("guideShown", false);
        if (guiding) help.guide(0, () -> {
            guiding = false;
            getPreferences(MODE_PRIVATE).edit().putBoolean("guideShown", true).apply();
            if (resumed) startCamera();
        });
    }

    private static synchronized void installCrashLog(Context app) {
        if (installed) return;
        installed = true;
        Thread.UncaughtExceptionHandler defaultHandler =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            StringWriter stackTrace = new StringWriter();
            try (PrintWriter writer = new PrintWriter(stackTrace)) {
                throwable.printStackTrace(writer);
            }
            appendLog(app, "Uncaught exception on thread=" + thread.getName()
                    + "\n" + stackTrace);
            if (defaultHandler != null) {
                defaultHandler.uncaughtException(thread, throwable);
            }
        });
    }

    private void createUi() {
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        ui = new CameraUi(this, new CameraUi.Actions() {
            @Override public void shoot() { captureStill(); }
            @Override public void update() { refreshPreview(); }
            @Override public void storage() {
                if (slots.count() != 0 || activeShot != null || wantReference)
                    ui.message(getString(R.string.wait_save));
                else startActivity(new Intent(MainActivity.this, StorageActivity.class));
            }
            @Override public void help() { help.show(); }
            @Override public void logs() { shareLog(); }
            @Override public void preview() { reviewPhoto(); }
            @Override public void films() { openFilms(null); }
            @Override public void focus(float x, float y) {
                setAfRegionFromTouch(x, y, textureView.getWidth(), textureView.getHeight());
                triggerTapFocus();
            }
        });
        textureView = ui.texture;
        textureView.setSurfaceTextureListener(this);
        setContentView(ui);
        cameraManager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        logStep("onCreate complete");
    }

    @Override
    protected void onResume() {
        super.onResume();
        logStep("onResume");
        resumed = true;
        slots.observe(slotChanged);
        updateShutter();
        startBackgroundThread();
        if (deferredMessage != null) {
            notifySave(deferredMessage, false);
            deferredMessage = null;
        }
        if (!guiding) startCamera();
    }

    private void startCamera() {
        if (hasCameraPermission()) {
            logStep("Camera permission granted");
            openCameraWhenReady();
        } else {
            if (getPreferences(MODE_PRIVATE).getBoolean("askedCamera", false)) {
                showStatus("Tap the shutter to enable camera access.");
                return;
            }
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedCamera", true).apply();
            logStep("Camera permission missing");
            requestPermissions(new String[]{Manifest.permission.CAMERA},
                    REQUEST_CAMERA_PERMISSION);
        }
    }

    @Override
    protected void onPause() {
        logStep("onPause");
        resumed = false;
        wantReference = false;
        main.removeCallbacks(filmTimeout);
        slots.detach(slotChanged);
        closeCamera();
        stopBackgroundThread();
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_CAMERA_PERMISSION) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            openCameraWhenReady();
        } else {
            showStatus("Allow camera access in Android settings to take photos.");
        }
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
        logStep("onSurfaceTextureAvailable " + width + "x" + height);
        surfaceReady = true;
        configurePreviewTransform();
        if (resumed && hasCameraPermission()) {
            openCameraWhenReady();
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) {
        configurePreviewTransform();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
        surfaceReady = false;
        closeCamera();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
        // プレビュー表示中は特に処理しない。
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void openCameraWhenReady() {
        if (guiding || incompatible) return;
        logStep("openCameraWhenReady started");
        if (!resumed) {
            logStep("Skipping camera open while paused");
            return;
        }
        if (!surfaceReady) {
            logStep("Waiting for the preview surface");
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            logStep("Waiting for camera permission");
            return;
        }
        if (textureView.getSurfaceTexture() == null) {
            logStep("Waiting for SurfaceTexture");
            return;
        }
        if (opening || cameraDevice != null || captureSession != null) {
            logStep("Camera or session already open");
            return;
        }

        try {
            opening = true;
            final int token = ++generation;
            if (!selectBackCamera()) {
                opening = false;
                incompatible = true;
                unsupportedCamera();
                return;
            }
            logStep("Selected rear camera ID=" + cameraId
                    + " previewSize=" + previewSize);
            CameraDevice.StateCallback stateCallback = new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    if (token != generation || !resumed || !surfaceReady) {
                        camera.close();
                        return;
                    }
                    opening = false;
                    logStep("onOpened cameraId=" + cameraId);
                    cameraDevice = camera;
                    createPreviewSession();
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    logStep("onDisconnected cameraId=" + cameraId);
                    if (camera != cameraDevice) camera.close();
                    if (token != generation) return;
                    closeCamera();
                    showStatus("Camera disconnected.");
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    logStep("onError cameraId=" + cameraId + " error=" + error);
                    if (camera != cameraDevice) camera.close();
                    if (token != generation) return;
                    closeCamera();
                    showStatus("Could not open the camera (error " + error + ").");
                }
            };
            logStep("Opening camera ID=" + cameraId);
            cameraManager.openCamera(cameraId, stateCallback, main);
        } catch (Throwable throwable) {
            opening = false;
            logError("Camera initialization failed", throwable);
        }
    }

    private void unsupportedCamera() {
        help.info("Incompatible camera", "This beta needs an NX1-compatible rear camera with a 90° sensor, 5184 × 3888 and 640 × 480 YUV output, manual exposure and manual processing. You can still manage saved originals and recipes.");
    }

    private boolean selectBackCamera() throws CameraAccessException {
        String selectedId = null;
        Size selectedSize = null;
        Rect selectedArray = null;

        for (String id : cameraManager.getCameraIdList()) {
            CameraCharacteristics characteristics = cameraManager.getCameraCharacteristics(id);
            Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
            if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                continue;
            }

            if (!Integer.valueOf(90).equals(characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION))) continue;
            int[] caps = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            if (caps == null || java.util.Arrays.stream(caps).noneMatch(c ->
                    c == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
                    || java.util.Arrays.stream(caps).noneMatch(c ->
                    c == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)) continue;
            StreamConfigurationMap map = characteristics.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                continue;
            }
            Size[] yuv = map.getOutputSizes(ImageFormat.YUV_420_888);
            if (yuv == null || !java.util.Arrays.asList(yuv).containsAll(java.util.Arrays.asList(
                    new Size(5184, 3888), new Size(640, 480)))) continue;
            Size[] outputSizes = map.getOutputSizes(SurfaceTexture.class);
            if (outputSizes == null || outputSizes.length == 0) {
                continue;
            }

            Size size = choosePreviewSize(outputSizes);
            if (selectedId == null || isBetterPreviewSize(size, selectedSize)) {
                selectedId = id;
                selectedSize = size;
                selectedArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            }
        }

        if (selectedId == null) return false;
        cameraId = selectedId;
        previewSize = selectedSize;
        activeArray = selectedArray;
        return true;
    }

    private Size choosePreviewSize(Size[] sizes) {
        // 画面幅に近く、4:3を維持できるサイズを優先する。
        int targetWidth = Math.max(textureView.getWidth(), getResources().getDisplayMetrics().widthPixels);
        Size best = null;
        long bestScore = Long.MAX_VALUE;
        for (Size size : sizes) {
            double aspect = (double) size.getWidth() / size.getHeight();
            if (Math.abs(aspect - 4.0 / 3.0) > 0.02) {
                continue;
            }
            long score = Math.abs((long) size.getWidth() - targetWidth)
                    * Math.abs((long) size.getWidth() - targetWidth);
            if (score < bestScore) {
                best = size;
                bestScore = score;
            }
        }
        if (best != null) {
            return best;
        }

        // 4:3が無い機種では、アスペクト比の誤差が最も小さいサイズを選ぶ。
        for (Size size : sizes) {
            double error = Math.abs((double) size.getWidth() / size.getHeight() - 4.0 / 3.0);
            if (best == null || error < Math.abs((double) best.getWidth() / best.getHeight()
                    - 4.0 / 3.0)) {
                best = size;
            }
        }
        return best;
    }

    private boolean isBetterPreviewSize(Size candidate, Size current) {
        if (current == null) {
            return true;
        }
        long candidateDifference = Math.abs((long) candidate.getWidth() * 3
                - (long) candidate.getHeight() * 4);
        long currentDifference = Math.abs((long) current.getWidth() * 3
                - (long) current.getHeight() * 4);
        return candidateDifference < currentDifference;
    }

    private void setAfRegionFromTouch(float touchX, float touchY,
                                      int viewWidth, int viewHeight) {
        if (activeArray == null || viewWidth <= 0 || viewHeight <= 0) {
            showStatus("Wait for the camera to start, then tap to focus.");
            return;
        }

        float displayXRatio = Math.max(0.0f, Math.min(1.0f,
                touchX / viewWidth));
        float displayYRatio = Math.max(0.0f, Math.min(1.0f,
                touchY / viewHeight));

        // 縦持ち・センサー90度回転の対応:
        // 表示上部がセンサー左側なので、表示y比率はセンサーx方向へそのまま対応する。
        // 表示x比率はセンサーy方向に対応し、ここではセンサー下端から上端へ進む向きとする。
        int centerX = activeArray.left + Math.round(
                activeArray.width() * displayYRatio);
        int centerY = activeArray.bottom - Math.round(
                activeArray.height() * displayXRatio);
        int regionWidth = Math.max(1, activeArray.width() / 10);
        int regionHeight = Math.max(1, activeArray.height() / 10);

        int left = clamp(centerX - regionWidth / 2,
                activeArray.left, activeArray.right - regionWidth);
        int top = clamp(centerY - regionHeight / 2,
                activeArray.top, activeArray.bottom - regionHeight);
        afRegion = new MeteringRectangle(new Rect(left, top,
                left + regionWidth, top + regionHeight),
                MeteringRectangle.METERING_WEIGHT_MAX);
    }

    private void triggerTapFocus() {
        final CameraCaptureSession session = captureSession;
        if (session == null || cameraDevice == null
                || previewRequestBuilder == null || afRegion == null) {
            return;
        }

        final Object token = new Object();
        focusTag = token;
        try {
            CaptureRequest.Builder b = previewRequestBuilder;
            applySettings(b, ui.snapshot(), false);
            // START の直後に旧 CONTINUOUS_PICTURE が混ざると、初回の AF が解除される。
            // 同じ AUTO・測距領域の IDLE を先に登録し、CANCEL と START は一度だけ発行。
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            session.setRepeatingRequest(b.build(), previewCaptureCallback, main);
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
            CaptureRequest cancel = b.build();
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
            CaptureRequest start = b.build();
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            session.captureBurst(java.util.Arrays.asList(cancel, start),
                    new CameraCaptureSession.CaptureCallback() {
                        @Override public void onCaptureFailed(CameraCaptureSession source,
                                CaptureRequest request, CaptureFailure failure) {
                            if (source == captureSession && token == focusTag) {
                                cancelTapFocus();
                                refreshPreview();
                                showStatus("Tap to focus failed. " + failure.getReason());
                            }
                        }
                    }, main);
        } catch (CameraAccessException | RuntimeException error) {
            previewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                    CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            cancelTapFocus();
            refreshPreview();
            logError("Could not start autofocus", error);
        }
    }

    private void cancelTapFocus() {
        afRegion = null;
        focusTag = null;
        ui.clearFocusMarker();
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private void configurePreviewTransform() {
        if (textureView.getWidth() == 0 || textureView.getHeight() == 0) {
            return;
        }

        Matrix matrix = new Matrix();
        textureView.setTransform(matrix);
    }

    private void createPreviewSession() {
        logStep("Creating preview session");
        final CameraDevice device = cameraDevice;
        if (device == null || !surfaceReady) {
            return;
        }

        try {
            SurfaceTexture surfaceTexture = textureView.getSurfaceTexture();
            if (surfaceTexture == null) {
                return;
            }
            surfaceTexture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            if (previewSurface != null) {
                previewSurface.release();
            }
            previewSurface = new Surface(surfaceTexture);

            previewReader = ImageReader.newInstance(640, 480,
                    ImageFormat.YUV_420_888, 2);

            previewRequestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewRequestBuilder.addTarget(previewSurface);
            previewRequestBuilder.addTarget(previewReader.getSurface());
            applySettings(previewRequestBuilder, ui.snapshot(), false);

            stillReader = ImageReader.newInstance(5184, 3888,
                    ImageFormat.YUV_420_888, 2);
            final long[] lastHistogramMs = {0};
            previewReader.setOnImageAvailableListener(reader -> {
                Image image = null;
                try {
                    image = reader.acquireLatestImage();
                    if (image == null) {
                        return;
                    }

                    if (wantReference && image.getTimestamp() == referenceTimestamp) {
                        CameraFrame reference = new CameraFrame(image);
                        main.post(() -> {
                            if (reader == previewReader) launchFilms(reference, null);
                        });
                    }
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (now - lastHistogramMs[0] < 100) {
                        return;
                    }
                    lastHistogramMs[0] = now;

                    Image.Plane yPlane = image.getPlanes()[0];
                    ByteBuffer buffer = yPlane.getBuffer().duplicate();
                    int rowStride = yPlane.getRowStride();
                    int pixelStride = yPlane.getPixelStride();
                    int width = image.getWidth();
                    int height = image.getHeight();
                    int[] bins = new int[32];
                    for (int y = 0; y < height; y += 4) {
                        for (int x = 0; x < width; x += 4) {
                            bins[(buffer.get(y * rowStride + x * pixelStride) & 255) / 8]++;
                        }
                    }
                    main.post(() -> {
                        if (reader == previewReader) ui.histogram(bins);
                    });
                } catch (RuntimeException e) {
                    logError("Could not read preview frame", e);
                } finally {
                    if (image != null) {
                        image.close();
                    }
                }
            }, cameraHandler);
            logStep("Created still reader 5184x3888 YUV_420_888");
            stillCapture = new StillCapture(this, cameraHandler, stillReader, saveListener);

            logStep("Creating capture session");
            device.createCaptureSession(java.util.Arrays.asList(
                            previewSurface, stillReader.getSurface(),
                            previewReader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession session) {
                            logStep("onConfigured");
                            if (cameraDevice != device) {
                                session.close();
                                return;
                            }
                            captureSession = session;
                            try {
                                applySettings(previewRequestBuilder, ui.snapshot(), false);
                                session.setRepeatingRequest(previewRequestBuilder.build(),
                                        previewCaptureCallback, main);
                                logStep("Started repeating request");
                                runOnUiThread(MainActivity.this::configurePreviewTransform);
                                ui.hideStatus();
                            } catch (Throwable throwable) {
                                closeCamera();
                                logError("Could not start the preview", throwable);
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession session) {
                            if (device != cameraDevice) return;
                            logStep("onConfigureFailed");
                            closeCamera();
                            showStatus("Camera unavailable. Tap the shutter to retry.");
                        }
                    }, main);
        } catch (Throwable throwable) {
            closeCamera();
            logError("Could not prepare the preview", throwable);
        }
    }

    private void applyFlatSettings(CaptureRequest.Builder builder) {

        float[] linearCurve = new float[34];
        for (int i = 0; i <= 16; i++) {
            linearCurve[2 * i] = i / 16.0f;
            linearCurve[2 * i + 1] = i / 16.0f;
        }

        builder.set(CaptureRequest.TONEMAP_MODE,
                CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE);
        builder.set(CaptureRequest.TONEMAP_CURVE,
                new TonemapCurve(linearCurve, linearCurve, linearCurve));
        builder.set(CaptureRequest.NOISE_REDUCTION_MODE,
                CaptureRequest.NOISE_REDUCTION_MODE_OFF);
        builder.set(CaptureRequest.EDGE_MODE,
                CaptureRequest.EDGE_MODE_OFF);
        builder.set(CaptureRequest.HOT_PIXEL_MODE,
                CaptureRequest.HOT_PIXEL_MODE_OFF);
    }

    private void applySettings(CaptureRequest.Builder builder, CaptureContext.Settings s,
                               boolean still) {
        if (still && s.flat) applyFlatSettings(builder);
        // 露出やWBの変更、静止画リクエストでもタップ後のAFモードを保つ。
        MeteringRectangle[] regions = afRegion == null ? null : new MeteringRectangle[]{afRegion};
        builder.setTag(focusTag);
        builder.set(CaptureRequest.CONTROL_AE_REGIONS, regions);
        builder.set(CaptureRequest.CONTROL_AF_REGIONS, regions);
        builder.set(CaptureRequest.CONTROL_AWB_MODE, s.wb);
        int mode = afRegion == null ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                : CaptureRequest.CONTROL_AF_MODE_AUTO;
        builder.set(CaptureRequest.CONTROL_AF_MODE,
                s.focusLocked ? CaptureRequest.CONTROL_AF_MODE_OFF : mode);
        if (s.focusLocked) builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, s.distance);
        if (s.manual) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, s.exposureNs);
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, s.iso);
            builder.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(s.exposureNs, 33333333L));
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, s.evSteps);
        }
    }

    private void refreshPreview() {
        final CameraCaptureSession session = captureSession;
        if (session == null || cameraDevice == null || previewRequestBuilder == null) {
            return;
        }

        try {
            CaptureContext.Settings settings = ui.snapshot();
            if (settings.focusLocked) cancelTapFocus();
            applySettings(previewRequestBuilder, settings, false);
            session.setRepeatingRequest(previewRequestBuilder.build(),
                    previewCaptureCallback, main);
        } catch (CameraAccessException | IllegalStateException e) {
            showStatus("Could not update preview settings. " + e.getMessage());
        }
    }

    private void captureStill() {
        if (activeShot != null || wantReference) return;
        if (!hasCameraPermission()) { help.permission(); return; }
        if (incompatible) { unsupportedCamera(); return; }
        if (captureSession == null || cameraDevice == null || stillReader == null) {
            if (cameraDevice == null && !opening) openCameraWhenReady();
            showStatus("Starting camera…");
            return;
        }
        CaptureContext.Settings settings = ui.snapshot();
        File dir = getExternalFilesDir(null);
        if (dir == null || OriginalStore.remaining(StorageActivity.available(dir), settings.saveYuv, slots.count()) == 0) {
            help.info("Storage unavailable", dir == null ? "App storage is unavailable." : OriginalStore.LOW);
            return;
        }
        CaptureContext shot = new CaptureContext(System.currentTimeMillis(), settings);
        try {
            CaptureRequest.Builder request = cameraDevice.createCaptureRequest(
                    CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(stillReader.getSurface());
            applySettings(request, shot.settings, true);
            if (!slots.reserve(shot.order)) {
                ui.message("Saving…");
                return;
            }
            activeShot = shot;
            ui.shooting(true);
            showStatus("Taking photo…");
            stillCapture.submit(captureSession, request.build(), shot);
        } catch (CameraAccessException | RuntimeException error) {
            slots.release(shot.order);
            resetShutter();
            logError("Could not start capture", error);
        }
    }

    private void resetShutter() {
        activeShot = null;
        updateShutter();
    }

    private void updateShutter() {
        ui.shooting(activeShot != null || slots.full());
    }

    private final StillCapture.Listener saveListener = new StillCapture.Listener() {
        @Override public void copied(CaptureContext shot, long elapsed) {
            main.post(() -> {
                if (activeShot != shot || !resumed || isDestroyed()) return;
                resetShutter();
                ui.message(slots.full() ? "Saving… Wait before taking another photo." : "Saving…");
            });
            logStep(shot.baseName + " Frame received in " + elapsed + "ms");
        }

        @Override public void finished(CaptureContext shot, CaptureStorage storage,
                                       SaveReport report, long elapsed) {
            saved(shot, storage, report, elapsed);
        }
    };

    private void saved(CaptureContext shot, CaptureStorage storage, SaveReport report, long elapsed) {
        String message = report.message();
        logStep(shot.baseName + " " + elapsed + "ms " + message + " " + storage.timings());
        android.graphics.Bitmap decoded = null;
        try {
            decoded = storage.preview(32);
        } catch (IOException | RuntimeException e) {
            logStep("Could not load the thumbnail. " + e);
        }
        final android.graphics.Bitmap thumbnail = decoded;
        main.post(() -> {
            slots.release(shot.order);
            if (isFinishing() || isDestroyed()) return;
            if (thumbnail != null && shot.order > lastPhotoOrder) {
                lastPhoto = storage;
                lastPhotoOrder = shot.order;
                ui.thumbnail(thumbnail);
            }
            if (activeShot == shot) {
                resetShutter();
                if (!storage.hasFrame() && resumed && surfaceReady) {
                    // タイムアウト後の遅延フレームを次の撮影に渡さない。
                    closeCamera();
                    openCameraWhenReady();
                }
            }
            if (!resumed) {
                if (!report.complete()) deferredMessage = message;
                return;
            }
            if (!report.complete()) notifySave(message, false);
            else if (activeShot == null) notifySave(slots.count() == 0 ? message : "Saving the next photo…", true);
        });
    }

    private void notifySave(String message, boolean success) {
        if (success) {
            ui.message(message);
        } else {
            new android.app.AlertDialog.Builder(this).setTitle(getString(R.string.capture_notice))
                    .setMessage(message).setPositiveButton(getString(R.string.close), null).show();
        }
    }

    private static final int FILMS = 51;
    private volatile boolean wantReference;
    private volatile long referenceTimestamp = -1;
    private final Runnable filmTimeout = () -> launchFilms(null, null);

    private void openFilms(String original) {
        if (slots.count() != 0 || activeShot != null) {
            ui.message(getString(R.string.wait_save));
            return;
        }
        if (wantReference) return;
        wantReference = true;
        if (original != null || previewReader == null || cameraDevice == null || captureSession == null) {
            launchFilms(null, original);
            return;
        }
        // 通常のファインダーには端末のトーン補正がある。現像用にフラットな1フレームだけ要求。
        referenceTimestamp = -1;
        try {
            CaptureRequest.Builder request = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(previewReader.getSurface());
            applySettings(request, ui.snapshot(), false);
            applyFlatSettings(request);
            captureSession.capture(request.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureStarted(CameraCaptureSession session, CaptureRequest capture,
                                                       long timestamp, long frameNumber) {
                    referenceTimestamp = timestamp;
                }
            }, cameraHandler);
            main.postDelayed(filmTimeout, 1200);
        } catch (CameraAccessException | RuntimeException e) {
            logError("Could not capture a reference frame", e);
            launchFilms(null, null);
        }
    }

    private void launchFilms(CameraFrame reference, String original) {
        if (!wantReference) return;
        wantReference = false;
        main.removeCallbacks(filmTimeout);
        if (!resumed || activeShot != null || slots.count() != 0) return;
        FilmActivity.reference = reference;
        startActivityForResult(new Intent(this, FilmActivity.class).putExtra("source", original), FILMS);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == FILMS && result == RESULT_OK) ui.useRecipe();
    }

    private void reviewPhoto() {
        final CaptureStorage photo = lastPhoto;
        if (photo == null || cameraHandler == null) {
            ui.message(getString(R.string.no_photos));
            return;
        }
        cameraHandler.post(() -> {
            try {
                android.graphics.Bitmap bitmap = photo.preview(4);
                if (bitmap == null) throw new IOException("Could not open the photo.");
                main.post(() -> {
                    if (!resumed || isDestroyed() || isFinishing()) return;
                    android.widget.ImageView view = new android.widget.ImageView(this);
                    view.setImageBitmap(bitmap);
                    view.setAdjustViewBounds(true);
                    android.app.AlertDialog.Builder dialog = new android.app.AlertDialog.Builder(this)
                            .setView(view).setPositiveButton(getString(R.string.close), null);
                    File dir = getExternalFilesDir(null);
                    if (photo.original() != null && dir != null && new File(dir, photo.original()).isFile()) {
                        dialog.setNeutralButton(getString(R.string.redevelop), (d, which) -> openFilms(photo.original()));
                    }
                    dialog.show();
                });
            } catch (IOException | RuntimeException error) {
                logError("Could not load the photo", error);
            }
        });
    }

    private void closeCamera() {
        generation++;
        cancelTapFocus();
        opening = false;
        resetShutter();
        if (captureSession != null) captureSession.close();
        captureSession = null;
        if (cameraDevice != null) cameraDevice.close();
        cameraDevice = null;
        previewRequestBuilder = null;
        if (previewSurface != null) previewSurface.release();
        previewSurface = null;

        final ImageReader preview = previewReader;
        final ImageReader still = stillReader;
        final StillCapture pipeline = stillCapture;
        previewReader = null;
        stillReader = null;
        stillCapture = null;
        if (cameraHandler != null) {
            cameraHandler.post(() -> {
                if (preview != null) {
                    preview.setOnImageAvailableListener(null, null);
                    preview.close();
                }
                if (still != null) {
                    still.setOnImageAvailableListener(null, null);
                    still.close();
                }
                if (pipeline != null) pipeline.close();
            });
        }
    }

    private void startBackgroundThread() {
        cameraThread = new HandlerThread("CameraBackground");
        cameraThread.start();
        cameraHandler = new Handler(cameraThread.getLooper());
    }

    private void stopBackgroundThread() {
        // 実行中のコピー・保存・解放は完了させ、UIスレッドからjoinしない。
        if (cameraThread != null) cameraThread.quitSafely();
        cameraThread = null;
        cameraHandler = null;
    }

    private void shareLog() {
        File directory = getExternalFilesDir(null);
        if (directory == null) {
            showStatus("App storage is unavailable.");
            return;
        }

        File logFile = new File(directory, "nx1camera-log.txt");
        if (!logFile.isFile()) {
            showStatus(getString(R.string.no_log));
            return;
        }

        try {
            String log = DiagnosticLog.read(logFile);
            new android.app.AlertDialog.Builder(this)
                    .setTitle("Review diagnostic log")
                    .setMessage("Check for device details, file names and timestamps before sharing.\n\n" + log)
                    .setPositiveButton("Share", (d, i) -> sendLog(log))
                    .setNegativeButton("Close", null)
                    .setNeutralButton("Clear", (d, i) -> new android.app.AlertDialog.Builder(this)
                            .setTitle("Clear this log?").setMessage("New events will still be logged.")
                            .setNegativeButton("Cancel", null).setPositiveButton("Clear", (a, b) ->
                                    showStatus(DiagnosticLog.clear(logFile) ? "Log cleared." : "Could not clear log.")).show())
                    .show();
        } catch (IOException | RuntimeException e) {
            showStatus("Could not read the log. " + e.getMessage());
        }
    }

    private void sendLog(String log) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, log);
        intent.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.log_subject, getString(R.string.app_name)));

        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share_chooser)));
        } catch (RuntimeException e) {
            showStatus("Could not share the log. " + e.getMessage());
        }
    }

    private void logError(String message, Throwable throwable) {
        StringWriter stackTrace = new StringWriter();
        try (PrintWriter writer = new PrintWriter(stackTrace)) {
            throwable.printStackTrace(writer);
        }
        logStep(message + ": " + throwable + "\n" + stackTrace);
        showStatus(message + ": " + throwable.getMessage());
    }

    private void logStep(String message) {
        appendLog(getApplicationContext(), message);
    }

    private static void appendLog(Context app, String message) {
        try {
            File directory = app.getExternalFilesDir(null);
            if (directory == null) {
                return;
            }
            if (!directory.exists() && !directory.mkdirs()) {
                return;
            }
            String timestamp = new SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
            File logFile = new File(directory, "nx1camera-log.txt");
            DiagnosticLog.append(logFile, timestamp + " " + message + System.lineSeparator());
        } catch (Exception ignored) {
            // ログ出力自体でアプリを終了させない。
        }
    }

    private void showStatus(final String message) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                ui.message(message);
            }
        });
    }
}
