package com.keji.notes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.util.AtomicFile;
import android.util.Log;
import com.googlecode.tesseract.android.ResultIterator;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;

final class TesseractImage {
    private static final String LANGUAGE = "chi_sim";
    private static final String MODEL = LANGUAGE + ".traineddata";

    private TesseractImage() {}

    static String readText(Context context, File file) throws IOException {
        File data = prepareModel(context);
        Bitmap bitmap = MediaNoteInputs.imageBitmap(file);
        try {
            TessBaseAPI api = new TessBaseAPI();
            try {
                if (!api.init(data.getAbsolutePath(), LANGUAGE, TessBaseAPI.OEM_LSTM_ONLY)) {
                    throw new IOException("无法加载 Tesseract 中文模型");
                }
                api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
                api.setImage(bitmap);
                String text = api.getUTF8Text();
                if (text == null || text.trim().isEmpty()) return OfflineImage.requireText("");
                return OfflineImage.requireText(format(api, bitmap, text));
            } finally {
                api.recycle();
            }
        } catch (RuntimeException | LinkageError error) {
            Log.e("TesseractImage", "Local OCR failed", error);
            throw new IOException("Tesseract 本机识别未完成", error);
        } finally {
            bitmap.recycle();
        }
    }

    private static String format(TessBaseAPI api, Bitmap bitmap, String fallback) {
        ResultIterator iterator = api.getResultIterator();
        if (iterator == null) return fallback;
        try {
            int lineLevel = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE;
            int paragraphLevel = TessBaseAPI.PageIteratorLevel.RIL_PARA;
            int paragraph = 0;
            var lines = new ArrayList<ImageText.Line>();
            iterator.begin();
            do {
                if (iterator.isAtBeginningOf(paragraphLevel)) paragraph++;
                String text = iterator.getUTF8Text(lineLevel);
                Rect bounds = iterator.getBoundingRect(lineLevel);
                if (text != null && !text.trim().isEmpty() && bounds != null && !bounds.isEmpty()) {
                    lines.add(new ImageText.Line(text.trim(), bounds.left, bounds.top, bounds.right, bounds.bottom, paragraph));
                }
            } while (iterator.next(lineLevel));
            return lines.isEmpty() ? fallback : ImageText.formatLocal(lines, bitmap.getWidth(), bitmap.getHeight());
        } finally {
            iterator.delete();
        }
    }

    private static synchronized File prepareModel(Context context) throws IOException {
        File root = new File(context.getFilesDir(), "tesseract-4.1");
        File directory = new File(root, "tessdata");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建 Tesseract 模型目录");
        File model = new File(directory, MODEL);
        if (model.length() == 2_469_156) return root;
        AtomicFile destination = new AtomicFile(model);
        try (var input = context.getAssets().open("tesseract/" + MODEL)) {
            FileOutputStream output = destination.startWrite();
            try {
                byte[] buffer = new byte[16_384];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                destination.finishWrite(output);
            } catch (IOException error) {
                destination.failWrite(output);
                throw error;
            }
        }
        return root;
    }
}
