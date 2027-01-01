// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.CompoundButton;

/**
 * Material 3 switch: a 52x32dp track; the handle grows from 16dp (off) to
 * 24dp with a check (on) and to 28dp while pressed, moving on a spring.
 */
public final class M3Switch extends CompoundButton {
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCheck = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    private final Path mPath = new Path();
    private final float mDp;
    private float mPos, mPress;
    private ValueAnimator mPosAnim, mPressAnim;
    private boolean mBuilt;

    public M3Switch(Context c) {
        super(c);
        mDp = c.getResources().getDisplayMetrics().density;
        setButtonDrawable(null);
        setBackground(null);
        // Made without a style, a CompoundButton is not clickable: taps did nothing
        setClickable(true);
        setFocusable(true);
        mCheck.setStyle(Paint.Style.STROKE);
        mCheck.setStrokeCap(Paint.Cap.ROUND);
        mCheck.setStrokeJoin(Paint.Join.ROUND);
        mCheck.setStrokeWidth(2 * mDp);
        mBuilt = true;
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return android.widget.Switch.class.getName();
    }

    @Override
    public void setChecked(boolean on) {
        boolean was = isChecked();
        super.setChecked(on);
        if (!mBuilt) return;
        if (!isAttachedToWindow() || !isLaidOut()) {
            mPos = on ? 1f : 0f;
            invalidate();
        } else if (was != on) {
            if (mPosAnim != null) mPosAnim.cancel();
            mPosAnim = Motion.animate(mPos, on ? 1f : 0f, Motion.BOUNCY, a -> {
                mPos = (float) a.getAnimatedValue();
                invalidate();
            });
        }
    }

    @Override
    public boolean performClick() {
        performHapticFeedback(isChecked() ? HapticFeedbackConstants.TOGGLE_OFF
                : HapticFeedbackConstants.TOGGLE_ON);
        return super.performClick();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) press(true);
        else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) press(false);
        return super.onTouchEvent(e);
    }

    private void press(boolean down) {
        if (mPressAnim != null) mPressAnim.cancel();
        mPressAnim = Motion.animate(mPress, down ? 1f : 0f, Motion.FAST, a -> {
            mPress = (float) a.getAnimatedValue();
            invalidate();
        });
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension((int) (52 * mDp), (int) (48 * mDp));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Context c = getContext();
        float d = mDp, w = 52 * d, th = 32 * d;
        float top = (getHeight() - th) / 2f;
        int primary = Theme.color(c, R.color.accent);
        int onPrimary = Theme.color(c, R.color.on_accent);
        int offTrack = Theme.color(c, R.color.surface_high);
        int outline = Theme.color(c, R.color.outline);
        float alpha = isEnabled() ? 1f : 0.38f;

        // Track
        mRect.set(d, top + d, w - d, top + th - d);
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(Motion.lerpColor(offTrack, primary, mPos));
        mPaint.setAlpha(Math.round(255 * alpha));
        canvas.drawRoundRect(mRect, th / 2, th / 2, mPaint);
        if (mPos < 1f) {
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(2 * d);
            mPaint.setColor(outline);
            mPaint.setAlpha(Math.round(255 * alpha * (1f - mPos)));
            canvas.drawRoundRect(mRect, th / 2, th / 2, mPaint);
        }

        // Handle: 16dp off, 24dp on, 28dp pressed
        float size = Motion.lerp(Motion.lerp(16, 24, Math.min(1f, Math.max(0f, mPos))), 28, mPress) * d;
        float cx = Motion.lerp(16 * d, w - 16 * d, mPos), cy = top + th / 2;
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(Motion.lerpColor(outline, onPrimary, Math.min(1f, Math.max(0f, mPos))));
        mPaint.setAlpha(Math.round(255 * alpha));
        canvas.drawCircle(cx, cy, size / 2, mPaint);

        // Check mark on the handle when on
        if (mPos > 0.5f) {
            float s = 7 * d * Math.min(1f, (mPos - 0.5f) * 2);
            mPath.reset();
            mPath.moveTo(cx - s, cy);
            mPath.lineTo(cx - s * 0.3f, cy + s * 0.7f);
            mPath.lineTo(cx + s, cy - s * 0.7f);
            mCheck.setColor(Theme.color(c, R.color.on_primary_container));
            mCheck.setAlpha(Math.round(255 * alpha));
            canvas.drawPath(mPath, mCheck);
        }
    }
}
