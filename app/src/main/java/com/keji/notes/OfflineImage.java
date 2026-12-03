package com.keji.notes;

import android.graphics.Bitmap;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class OfflineImage {
    static String readText(File file) throws IOException {
        Bitmap bitmap = MediaNoteInputs.imageBitmap(file);
        try (TextRecognizer recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())) {
            return requireText(Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 45, TimeUnit.SECONDS)
                .getText());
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

    static String requireText(String text) throws IOException {
        String clean = ImageText.normalize(text);
        if (clean.replace("[字迹不清]", "").replace("[无可读文字]", "").trim().isEmpty()) {
            throw new IOException("图片中没有识别到文字，请换一张清晰的板书或讲义");
        }
        return clean;
    }
}
