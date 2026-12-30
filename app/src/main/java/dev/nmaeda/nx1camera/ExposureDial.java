package dev.nmaeda.nx1camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.SeekBar;

/** 目盛りをドラッグして中央の指標に合わせる。キー操作も SeekBar に委ねる。 */
final class ExposureDial extends SeekBar {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final GestureDetector gestures;
    private DialScale scale = DialScale.EV;
    private int anchor;
    private boolean resetting, clicked;

    ExposureDial(Context context) {
        super(context);
        setPadding(0, 0, 0, 0);
        setBackground(null);
        setKeyProgressIncrement(1);
        paint.setTextAlign(Paint.Align.CENTER);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                anchor = getProgress();
                resetting = false;
                return true;
            }

            @Override public boolean onScroll(MotionEvent first, MotionEvent now, float dx, float dy) {
                if (first != null && !resetting) move(anchor + Math.round((first.getX() - now.getX()) / spacing()));
                return true;
            }

            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (!resetting) move(getProgress() + Math.round((e.getX() - getWidth() / 2f) / spacing()));
                clicked = true;
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                resetting = true;
                move(scale.initial());
                return true;
            }
        });
        gestures.setIsLongpressEnabled(false);
    }

    void select(DialScale scale, int index) {
        this.scale = scale;
        setMax(scale.max());
        setProgress(index);
        setKeyProgressIncrement(1);
        invalidate();
    }

    private void move(int index) {
        int old = getProgress();
        setProgress(index);
        if (getProgress() != old) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        clicked = false;
        boolean handled = gestures.onTouchEvent(event);
        if (clicked) performClick();
        return handled;
    }

    @Override public boolean performClick() { return super.performClick(); }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            // 戻るジェスチャーの除外はダイヤルの高さに限る。
            setSystemGestureExclusionRects(java.util.Collections.singletonList(
                    new android.graphics.Rect(0, 0, w, h)));
        }
    }

    private float spacing() {
        return getWidth() / (scale == DialScale.SS || scale == DialScale.WB ? 3f : 5f);
    }

    @Override protected synchronized void onDraw(Canvas canvas) {
        float h = getHeight(), w = getWidth();
        paint.setTextSize(Math.min(w / 23, h * .29f));
        paint.setColor(0xff353637);
        canvas.drawLine(w * .05f, 0, w * .95f, 0, paint);
        for (int i = -2; i <= 2; i++) {
            int pos = getProgress() + i;
            if (pos < 0 || pos > scale.max()) continue;
            float x = w / 2 + i * spacing();
            if (x < 0 || x > w) continue;
            paint.setColor(i == 0 ? CameraUi.AMBER : 0xffc3c4c5);
            paint.setStrokeWidth(i == 0 ? 4 : 2);
            canvas.drawLine(x, h * .16f, x, h * (i == 0 ? .53f : .41f), paint);
            canvas.drawText(scale.label(pos), x, h * .87f, paint);
        }
    }
}
