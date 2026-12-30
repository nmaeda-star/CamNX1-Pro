package dev.nmaeda.nx1camera;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class Nv21Processor {
    private Nv21Processor() {}

    // YUV_420_888 の U/V が同じバッファを共有するとは限らない。
    static void copyPlane(ByteBuffer source, int stride, int step, int width, int height,
                          byte[] out, int offset, int outStep) {
        ByteBuffer buffer = source.slice();
        byte[] row = new byte[(width - 1) * step + 1];
        for (int y = 0; y < height; y++) {
            buffer.position(y * stride);
            if (step == 1 && outStep == 1) {
                buffer.get(out, offset, width);
                offset += width;
            } else {
                buffer.get(row);
                for (int x = 0; x < width; x++) {
                    out[offset] = row[x * step];
                    offset += outStep;
                }
            }
        }
    }

    static byte[] rotateNv21Clockwise(byte[] nv21, int width, int height) {
        byte[] rotated = new byte[nv21.length];
        int yPlaneSize = width * height;
        int threadCount = Runtime.getRuntime().availableProcessors();
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            List<Future<?>> futures = new ArrayList<>();

            // 回転後のY行を出力行範囲で分割する。
            for (int task = 0; task < threadCount; task++) {
                final int startRow = width * task / threadCount;
                final int endRow = width * (task + 1) / threadCount;
                if (startRow >= endRow) {
                    continue;
                }

                futures.add(executor.submit(() -> {
                    for (int outputX = startRow; outputX < endRow; outputX++) {
                        for (int outputY = 0; outputY < height; outputY++) {
                            int sourceY = height - 1 - outputY;
                            int sourceIndex = sourceY * width + outputX;
                            int destinationIndex = outputX * height + outputY;
                            rotated[destinationIndex] = nv21[sourceIndex];
                        }
                    }
                }));
            }

            for (Future<?> future : futures) {
                future.get();
            }

            int chromaWidth = width / 2;
            int chromaHeight = height / 2;
            futures.clear();

            // 色差も出力列数を分割対象とし、各VUペアをまとめて移動する。
            for (int task = 0; task < threadCount; task++) {
                final int startRow = chromaWidth * task / threadCount;
                final int endRow = chromaWidth * (task + 1) / threadCount;
                if (startRow >= endRow) {
                    continue;
                }

                futures.add(executor.submit(() -> {
                    for (int outputX = startRow; outputX < endRow; outputX++) {
                        for (int outputY = 0; outputY < chromaHeight; outputY++) {
                            int sourceY = chromaHeight - 1 - outputY;
                            int sourceIndex = yPlaneSize
                                    + 2 * (sourceY * chromaWidth + outputX);
                            int destinationIndex = yPlaneSize
                                    + 2 * (outputX * chromaHeight + outputY);
                            rotated[destinationIndex] = nv21[sourceIndex];
                            rotated[destinationIndex + 1] = nv21[sourceIndex + 1];
                        }
                    }
                }));
            }

            for (Future<?> future : futures) {
                future.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new RuntimeException(cause);
        } finally {
            executor.shutdownNow();
        }

        return rotated;
    }

    static byte[] developNv21(byte[] data, int width, int height) {
        return developNv21(data, width, height, FilmRecipe.ORIGINAL);
    }

    static byte[] developNv21(byte[] data, int width, int height, FilmRecipe recipe) {
        return process(data, width, height, recipe, false);
    }

    static byte[] rotateAndDevelopNv21Clockwise(byte[] data, int width, int height) {
        return rotateAndDevelopNv21Clockwise(data, width, height, FilmRecipe.ORIGINAL);
    }

    static byte[] rotateAndDevelopNv21Clockwise(byte[] data, int width, int height, FilmRecipe recipe) {
        return process(data, width, height, recipe, true);
    }

    private static byte[] process(byte[] nv21, int width, int height, FilmRecipe recipe, boolean rotate) {
        FilmRecipe.Tables tables = new FilmRecipe.Tables(recipe);
        int[] luminanceLut = tables.y, uLut = tables.u, vLut = tables.v;
        float[] vignetteLut = tables.falloff;
        int outputWidth = rotate ? height : width;
        int outputHeight = rotate ? width : height;
        int yPlaneSize = width * height;
        float centerX = (outputWidth - 1) / 2.0f;
        float centerY = (outputHeight - 1) / 2.0f;
        float radiusScaleX = outputWidth / 2.0f;
        float radiusScaleY = outputHeight / 2.0f;
        float[] dxSquared = new float[outputWidth];
        for (int x = 0; x < outputWidth; x++) {
            float dx = (x - centerX) / radiusScaleX;
            dxSquared[x] = dx * dx;
        }

        byte[] rotated = rotate ? new byte[nv21.length] : nv21;
        int threadCount = yPlaneSize < 500000 ? 1 : Runtime.getRuntime().availableProcessors();
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        try {
            List<Future<?>> futures = new ArrayList<>();
            int rowsPerTask = (outputHeight + threadCount - 1) / threadCount;
            for (int task = 0; task < threadCount; task++) {
                final int startY = task * rowsPerTask;
                final int endY = Math.min(outputHeight, startY + rowsPerTask);
                if (startY >= endY) {
                    continue;
                }

                futures.add(executor.submit(() -> {
                    long randomState;
                    for (int y = startY; y < endY; y++) {
                        randomState = 42L + y;
                        float dy = (y - centerY) / radiusScaleY;
                        float dySquared = dy * dy;
                        int rowStart = y * outputWidth;
                        for (int x = 0; x < outputWidth; x++) {
                            float r2 = dxSquared[x] + dySquared;
                            float vignette = 1.0f;
                            if (r2 > 0.36f) {
                                int quantized = Math.min(1024,
                                        (int) (r2 / 2.0f * 1024.0f));
                                vignette = vignetteLut[quantized];
                            }
                            int index = rowStart + x;
                            int sourceIndex = rotate ? (height - 1 - x) * width + y : index;

                            float noise = 0.0f;
                            for (int i = 0; i < 3; i++) {
                                randomState ^= randomState << 13;
                                randomState ^= randomState >>> 7;
                                randomState ^= randomState << 17;
                                float uniform = (float) ((randomState >>> 11)
                                        * (2.0 / 9007199254740992.0) - 1.0);
                                noise += uniform;
                            }
                            noise *= tables.grain;

                            float value = luminanceLut[nv21[sourceIndex] & 0xff]
                                    * vignette + noise;
                            int output = (int) (value + 0.5f);
                            if (output < 0) {
                                output = 0;
                            } else if (output > 255) {
                                output = 255;
                            }
                            rotated[index] = (byte) output;
                        }
                    }
                }));
            }

            for (Future<?> future : futures) {
                future.get();
            }

            int chromaWidth = width / 2;
            int chromaHeight = height / 2;
            int chromaOutputWidth = outputWidth / 2;
            int chromaOutputHeight = outputHeight / 2;
            int chromaRowBytes = chromaOutputWidth * 2;
            int rowsPerChromaTask = (chromaOutputHeight + threadCount - 1)
                    / threadCount;
            futures.clear();
            for (int task = 0; task < threadCount; task++) {
                final int startY = task * rowsPerChromaTask;
                final int endY = Math.min(chromaOutputHeight,
                        startY + rowsPerChromaTask);
                if (startY >= endY) {
                    continue;
                }

                futures.add(executor.submit(() -> {
                    for (int y = startY; y < endY; y++) {
                        for (int x = 0; x < chromaRowBytes; x += 2) {
                            int chromaX = x / 2;
                            int destinationIndex = yPlaneSize + y * outputWidth + x;
                            int sourceIndex = rotate ? yPlaneSize + 2 * (
                                    (chromaHeight - 1 - chromaX) * chromaWidth + y)
                                    : destinationIndex;
                            rotated[destinationIndex] =
                                    (byte) vLut[nv21[sourceIndex] & 0xff];
                            rotated[destinationIndex + 1] =
                                    (byte) uLut[nv21[sourceIndex + 1] & 0xff];
                        }
                    }
                }));
            }

            for (Future<?> future : futures) {
                future.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new RuntimeException(cause);
        } finally {
            executor.shutdownNow();
        }

        return rotated;
    }

}
