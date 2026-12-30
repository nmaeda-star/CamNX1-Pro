package dev.nmaeda.nx1camera;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.RggbChannelVector;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Rational;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

final class CaptureStorage {
    private final Context app;
    private final String baseName;
    private boolean yuvSaved;
    private final String jpegName;
    private final SaveReport report = new SaveReport();
    private Uri jpegUri;
    private boolean receivedFrame;
    private String timings = "";

    String timings() { return timings; }

    boolean hasFrame() { return receivedFrame; }

    CaptureStorage(Context app, String baseName) {
        this.app = app.getApplicationContext();
        this.baseName = baseName;
        jpegName = baseName + ".jpg";
    }

    String original() { return yuvSaved ? baseName + ".nv21" : null; }

    SaveReport save(CaptureContext shot, CameraFrame frame, TotalCaptureResult result) {
        receivedFrame = true;
        int width = frame.height;
        int height = frame.width;
        CaptureContext.Settings settings = shot.settings;
        long start = System.nanoTime();
        long rotation = 0, yuvWrite = 0;
        byte[] data;
        if (settings.develop && !settings.saveYuv) {
            data = Nv21Processor.rotateAndDevelopNv21Clockwise(
                    frame.bytes, frame.width, frame.height, settings.recipe);
        } else {
            byte[] rotated = Nv21Processor.rotateNv21Clockwise(frame.bytes, frame.width, frame.height);
            rotation = System.nanoTime() - start;
            // 現像前に書き切る。フル解像度バッファをもう1枚複製しない。
            if (settings.saveYuv) {
                report.attempt("YUV", () -> {
                    SaveReport.writeNew(file(null, ".nv21"), out -> out.write(rotated));
                    yuvSaved = true;
                });
                yuvWrite = System.nanoTime() - start - rotation;
            }
            data = settings.develop ? Nv21Processor.developNv21(rotated, width, height, settings.recipe) : rotated;
        }
        long ioStart = System.nanoTime();
        report.attempt("JPEG", () -> saveJpeg(data, width, height));
        if (result == null) report.warn("Capture data unavailable. Measured settings were omitted.");
        report.attempt("JSON", () -> saveMetadata(shot, frame, result));
        long done = System.nanoTime();
        timings = String.format(java.util.Locale.US,
                "Time (ms) conversion=%.1f rotation=%.1f processing=%.1f saving=%.1f total=%.1f",
                frame.conversionNanos() / 1e6, rotation / 1e6,
                (ioStart - start - rotation - yuvWrite) / 1e6,
                (done - ioStart + yuvWrite) / 1e6,
                (done - start + frame.conversionNanos()) / 1e6);
        return report;
    }

    private File file(String folder, String suffix) throws IOException {
        File dir = app.getExternalFilesDir(folder);
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) {
            throw new IOException("App storage is unavailable.");
        }
        return new File(dir, baseName + suffix);
    }

    private void saveJpeg(byte[] data, int width, int height) throws Exception {
        YuvImage image = new YuvImage(data, ImageFormat.NV21, width, height, null);
        SaveReport.Output writer = out -> {
            if (!image.compressToJpeg(new Rect(0, 0, width, height), 95, out)) {
                throw new IOException("JPEG encoding failed.");
            }
        };
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            File target = file("NX1Camera", ".jpg");
            SaveReport.writeNew(target, writer);
            jpegUri = Uri.fromFile(target);
            return;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, jpegName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/NX1Camera");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = app.getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Could not add the photo to MediaStore.");
        try {
            try (OutputStream out = app.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException("Could not open the destination.");
                writer.write(out);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (app.getContentResolver().update(uri, values, null, null) != 1) {
                throw new IOException("Could not publish the JPEG.");
            }
            jpegUri = uri;
        } catch (Exception error) {
            try {
                app.getContentResolver().delete(uri, null, null);
            } catch (RuntimeException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    Bitmap preview(int sample) throws IOException {
        if (jpegUri == null) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        try (InputStream in = app.getContentResolver().openInputStream(jpegUri)) {
            return BitmapFactory.decodeStream(in, null, options);
        }
    }

    private void saveMetadata(CaptureContext shot, CameraFrame frame, TotalCaptureResult result) throws Exception {
        CaptureContext.Settings s = shot.settings;
        JSONObject requested = new JSONObject()
                .put("manualExposure", s.manual).put("exposureTimeNs", s.exposureNs)
                .put("iso", s.iso).put("evSteps", s.evSteps).put("awbMode", s.wb)
                .put("focusLocked", s.focusLocked).put("focusDistance", s.distance)
                .put("flat", s.flat).put("develop", s.develop).put("saveYuv", s.saveYuv);
        JSONObject json = new JSONObject()
                .put("fileName", jpegName).put("timestampMillis", shot.startedMillis)
                .put("imageTimestampNs", frame.timestamp).put("metadataMatched", result != null)
                .put("jpegSaved", jpegUri != null).put("requested", requested)
                .put("width", frame.height).put("height", frame.width);
        json.put("yuvSaved", yuvSaved);
        if (s.develop) json.put("recipe", RecipeJson.object(s.recipe));
        if (result != null) {
            json.put("exposureTimeNs", result.get(CaptureResult.SENSOR_EXPOSURE_TIME));
            json.put("sensitivity", result.get(CaptureResult.SENSOR_SENSITIVITY));
            json.put("frameDurationNs", result.get(CaptureResult.SENSOR_FRAME_DURATION));
            json.put("focusDistance", result.get(CaptureResult.LENS_FOCUS_DISTANCE));
            Rational[] neutral = result.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT);
            if (neutral != null) {
                JSONArray values = new JSONArray();
                for (Rational value : neutral) values.put(value.doubleValue());
                json.put("neutralColorPoint", values);
            }
            RggbChannelVector gains = result.get(CaptureResult.COLOR_CORRECTION_GAINS);
            if (gains != null) {
                json.put("colorCorrectionGains", new JSONObject()
                        .put("R", gains.getRed()).put("Ge", gains.getGreenEven())
                        .put("Go", gains.getGreenOdd()).put("B", gains.getBlue()));
            }
        }
        writeMetadata(json);
    }

    static SaveReport redevelop(Context context, File original, FilmRecipe recipe) throws IOException {
        FilmSource source = FilmSource.read(original, 1);
        Nv21Processor.developNv21(source.bytes, source.width, source.height, recipe);
        long now = System.currentTimeMillis();
        CaptureStorage output = new CaptureStorage(context, "EDIT_" + now + "_" + java.util.UUID.randomUUID());
        output.report.attempt("JPEG", () -> output.saveJpeg(source.bytes, source.width, source.height));
        output.report.attempt("JSON", () -> output.writeMetadata(new JSONObject()
                .put("fileName", output.jpegName).put("timestampMillis", now)
                .put("sourceFile", original.getName()).put("jpegSaved", output.jpegUri != null)
                .put("width", source.width).put("height", source.height)
                .put("recipe", RecipeJson.object(recipe))));
        return output.report;
    }

    private void writeMetadata(JSONObject json) throws Exception {
        byte[] bytes = json.toString(2).getBytes(StandardCharsets.UTF_8);
        SaveReport.writeNew(file(null, ".json"), out -> out.write(bytes));
    }
}
