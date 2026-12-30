package dev.nmaeda.nx1camera;

import android.media.Image;

/** ImageReader を閉じた後も保持できるフレーム。 */
final class CameraFrame {
    final int width, height;
    final long timestamp;
    private long conversionNanos;

    long conversionNanos() { return conversionNanos; }
    final byte[] bytes;

    CameraFrame(int width, int height, long timestamp) {
        this.width = width;
        this.height = height;
        this.timestamp = timestamp;
        bytes = new byte[width * height * 3 / 2];
    }

    CameraFrame(Image image) {
        this(image.getWidth(), image.getHeight(), image.getTimestamp());
        long start = System.nanoTime();
        Image.Plane[] planes = image.getPlanes();
        copy(planes[0], width, height, 0, 1);
        copy(planes[2], width / 2, height / 2, width * height, 2);
        copy(planes[1], width / 2, height / 2, width * height + 1, 2);
        conversionNanos = System.nanoTime() - start;
    }

    private void copy(Image.Plane plane, int w, int h, int offset, int step) {
        Nv21Processor.copyPlane(plane.getBuffer(), plane.getRowStride(), plane.getPixelStride(),
                w, h, bytes, offset, step);
    }
}
