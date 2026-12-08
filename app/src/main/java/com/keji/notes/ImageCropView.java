package com.keji.notes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

final class ImageCropView extends View {
    private final Bitmap image;
    private final RectF bounds = new RectF();
    private final Path outline = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float[] corners = {0, 0, 1, 0, 1, 1, 0, 1};
    private int handle = -1;
    private int pointerId = MotionEvent.INVALID_POINTER_ID;
    private float offsetX;
    private float offsetY;

    ImageCropView(Context context, Bitmap image) {
        super(context);
        this.image = image;
        setContentDescription("图片正文选区，拖动四角调整");
    }

    void reset() {
        float[] full = {0, 0, 1, 0, 1, 1, 0, 1};
        System.arraycopy(full, 0, corners, 0, full.length);
        invalidate();
    }

    float[] selection() {
        return corners.clone();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        int inset = Ui.dp(getContext(), 14);
        float scale = Math.min(Math.max(1, width - 2 * inset) / (float) image.getWidth(),
            Math.max(1, height - 2 * inset) / (float) image.getHeight());
        float imageWidth = scale * image.getWidth();
        float imageHeight = scale * image.getHeight();
        bounds.set((width - imageWidth) / 2, (height - imageHeight) / 2,
            (width + imageWidth) / 2, (height + imageHeight) / 2);
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawBitmap(image, null, bounds, paint);
        outline.reset();
        outline.setFillType(Path.FillType.EVEN_ODD);
        outline.addRect(bounds, Path.Direction.CW);
        appendSelection();
        paint.setColor(0x99000000);
        canvas.drawPath(outline, paint);
        outline.reset();
        appendSelection();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 2));
        paint.setColor(Color.WHITE);
        canvas.drawPath(outline, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int corner = 0; corner < corners.length; corner += 2) {
            paint.setColor(Color.WHITE);
            canvas.drawCircle(x(corner), y(corner), Ui.dp(getContext(), 8), paint);
            paint.setColor(Ui.accent);
            canvas.drawCircle(x(corner), y(corner), Ui.dp(getContext(), 6), paint);
        }
    }

    private void appendSelection() {
        outline.moveTo(x(0), y(0));
        for (int corner = 2; corner < corners.length; corner += 2) outline.lineTo(x(corner), y(corner));
        outline.close();
    }

    private float x(int corner) { return bounds.left + corners[corner] * bounds.width(); }
    private float y(int corner) { return bounds.top + corners[corner + 1] * bounds.height(); }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                handle = -1;
                double nearest = Ui.dp(getContext(), 32);
                for (int corner = 0; corner < corners.length; corner += 2) {
                    double distance = Math.hypot(event.getX() - x(corner), event.getY() - y(corner));
                    if (distance < nearest) {
                        nearest = distance;
                        handle = corner;
                    }
                }
                if (handle < 0) return super.onTouchEvent(event);
                pointerId = event.getPointerId(0);
                offsetX = x(handle) - event.getX();
                offsetY = y(handle) - event.getY();
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                int pointer = event.findPointerIndex(pointerId);
                if (handle >= 0 && pointer >= 0) moveHandle(event.getX(pointer) + offsetX, event.getY(pointer) + offsetY);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) != pointerId) return true;
                // The tracked finger was lifted while another finger remains down.
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                handle = -1;
                pointerId = MotionEvent.INVALID_POINTER_ID;
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return true;
        }
    }

    private void moveHandle(float x, float y) {
        float previousX = corners[handle];
        float previousY = corners[handle + 1];
        corners[handle] = Math.max(0, Math.min(1, (x - bounds.left) / bounds.width()));
        corners[handle + 1] = Math.max(0, Math.min(1, (y - bounds.top) / bounds.height()));
        if (OfflineImage.validCrop(corners)) {
            invalidate();
        } else {
            corners[handle] = previousX;
            corners[handle + 1] = previousY;
        }
    }
}
