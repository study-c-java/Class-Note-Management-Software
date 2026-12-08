package com.keji.notes;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;

final class ImageComparisonView extends LinearLayout {
    final File file;

    ImageComparisonView(Activity activity, File file) {
        super(activity);
        this.file = file;
        setTag(ImageComparisonView.class);
        setOrientation(VERTICAL);
        setBackground(Ui.shape(android.graphics.Color.WHITE, Ui.dp(activity, 12)));
        Ui.pad(this, 8);

        TextView caption = Ui.label(activity, "原图");
        addView(caption);
        Preview preview = new Preview(activity);
        addView(preview, new LayoutParams(-1, 0, 1));
        new Thread(() -> {
            try {
                Bitmap bitmap = MediaNoteInputs.imageBitmap(file);
                activity.runOnUiThread(() -> {
                    if (activity.isDestroyed() || activity.isFinishing()) {
                        bitmap.recycle();
                        return;
                    }
                    preview.setBitmap(bitmap);
                    caption.setText("原图 · 双指缩放");
                });
            } catch (IOException | RuntimeException error) {
                activity.runOnUiThread(() -> caption.setText("无法读取原图"));
            }
        }, "keshi-image-preview").start();
    }

    private static final class Preview extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF bounds = new RectF();
        private final GestureDetector gestures;
        private final ScaleGestureDetector scaling;
        private Bitmap bitmap;
        private float zoom = 1;
        private float left;
        private float top;

        Preview(Activity activity) {
            super(activity);
            setContentDescription("原始课堂图片");
            scaling = new ScaleGestureDetector(activity, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    zoomAt(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                    return true;
                }
            });
            scaling.setQuickScaleEnabled(false);
            gestures = new GestureDetector(activity, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }

                @Override public boolean onScroll(MotionEvent start, MotionEvent end, float dx, float dy) {
                    if (!scaling.isInProgress() && end.getPointerCount() == 1) {
                        left -= dx;
                        top -= dy;
                        updateBounds();
                    }
                    return true;
                }

                @Override public boolean onDoubleTap(MotionEvent event) {
                    zoomAt(zoom > 1 ? 1 : 3, event.getX(), event.getY());
                    return true;
                }
            });
        }

        void setBitmap(Bitmap bitmap) {
            this.bitmap = bitmap;
            updateBounds();
        }

        private void zoomAt(float target, float x, float y) {
            float next = Math.max(1, Math.min(8, target));
            float factor = next / zoom;
            left = x - (x - left) * factor;
            top = y - (y - top) * factor;
            zoom = next;
            updateBounds();
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            if (width != oldWidth || height != oldHeight) {
                zoom = 1;
                updateBounds();
            }
        }

        private void updateBounds() {
            if (bitmap == null || getWidth() == 0 || getHeight() == 0) return;
            float fit = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
            float width = bitmap.getWidth() * fit * zoom;
            float height = bitmap.getHeight() * fit * zoom;
            left = position(left, getWidth(), width);
            top = position(top, getHeight(), height);
            bounds.set(left, top, left + width, top + height);
            invalidate();
        }

        private static float position(float offset, int viewport, float image) {
            if (image <= viewport) return (viewport - image) / 2;
            return Math.max(viewport - image, Math.min(0, offset));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (bitmap != null) canvas.drawBitmap(bitmap, null, bounds, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (bitmap == null) return super.onTouchEvent(event);
            scaling.onTouchEvent(event);
            gestures.onTouchEvent(event);
            return true;
        }
    }
}
