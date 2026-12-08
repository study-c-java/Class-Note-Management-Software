package com.keji.notes;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class OfflineImage {
    static String readText(File file) throws IOException {
        return readText(file, null);
    }

    static String readText(File file, float[] corners) throws IOException {
        Bitmap bitmap = MediaNoteInputs.imageBitmap(file);
        if (corners != null) bitmap = rectify(bitmap, corners);
        try (TextRecognizer recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())) {
            var result = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 45, TimeUnit.SECONDS);
            var lines = new ArrayList<ImageText.Line>();
            int blockIndex = 0;
            for (var block : result.getTextBlocks()) {
                for (var line : block.getLines()) {
                    Rect bounds = line.getBoundingBox();
                    if (bounds == null) return requireText(result.getText());
                    lines.add(new ImageText.Line(line.getText(), bounds.left, bounds.top,
                        bounds.right, bounds.bottom, blockIndex));
                }
                blockIndex++;
            }
            return requireText(lines.isEmpty() ? result.getText()
                : ImageText.formatLocal(lines, bitmap.getWidth(), bitmap.getHeight()));
        } catch (ExecutionException | TimeoutException error) {
            throw new IOException("本机图片识别未完成，请重试", error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("图片识别已中断", error);
        } catch (RuntimeException | LinkageError error) {
            android.util.Log.e("OfflineImage", "Could not run the native text recognizer", error);
            throw new IOException("本机图片识别组件无法运行", error);
        }
    }

    static Bitmap rectify(Bitmap image, float[] corners) throws IOException {
        if (!validCrop(corners)) throw new IOException("请框选有效的正文区域");
        if (java.util.Arrays.equals(corners, new float[] {0, 0, 1, 0, 1, 1, 0, 1})) return image;
        float[] source = corners.clone();
        for (int i = 0; i < source.length; i += 2) {
            source[i] *= image.getWidth();
            source[i + 1] *= image.getHeight();
        }
        int maxEdge = Math.max(image.getWidth(), image.getHeight());
        int width = Math.min(maxEdge, Math.round(Math.max(edge(source, 0, 2), edge(source, 4, 6))));
        int height = Math.min(maxEdge, Math.round(Math.max(edge(source, 0, 6), edge(source, 2, 4))));
        Matrix transform = new Matrix();
        float[] destination = {0, 0, width, 0, width, height, 0, height};
        if (width < 2 || height < 2 || !transform.setPolyToPoly(source, 0, destination, 0, 4)) {
            throw new IOException("选区太小，请扩大正文区域");
        }
        Bitmap cropped = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        new Canvas(cropped).drawBitmap(image, transform, new Paint(Paint.FILTER_BITMAP_FLAG));
        return cropped;
    }

    static boolean validCrop(float[] corners) {
        if (corners.length != 8) return false;
        for (float coordinate : corners) {
            if (!(coordinate >= 0 && coordinate <= 1)) return false;
        }
        for (int a = 0; a < 8; a += 2) {
            int b = (a + 2) % 8;
            int c = (a + 4) % 8;
            float turn = (corners[b] - corners[a]) * (corners[c + 1] - corners[b + 1])
                - (corners[b + 1] - corners[a + 1]) * (corners[c] - corners[b]);
            if (turn < 0.001f) return false;
        }
        return true;
    }

    private static float edge(float[] points, int from, int to) {
        return (float) Math.hypot(points[to] - points[from], points[to + 1] - points[from + 1]);
    }

    static String requireText(String text) throws IOException {
        String clean = DocumentText.imageSourceText(ImageText.normalize(text));
        if (clean.replace("[字迹不清]", "").replace("[无可读文字]", "").trim().isEmpty()) {
            throw new IOException("图片中没有识别到文字，请换一张清晰的板书或讲义");
        }
        return clean;
    }
}
