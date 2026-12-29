// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Material 3 Expressive wavy circular indicator: the filled part is a wave
 * that travels slowly around the ring, then a gap, then a flat track. The
 * value sits in the middle, the label under the ring.
 */
public final class RingGauge extends View {
    private static final float START = 135f, SWEEP = 270f;

    private final Paint mTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mValue = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mOval = new RectF();
    private final Path mWave = new Path();
    private final float mDp;
    private float mFraction, mPhase;
    private String mText = "-", mCaption;
    private ValueAnimator mAnim, mTravel;

    public RingGauge(Context c, String caption, int arcColor, int trackColor, int textColor) {
        super(c);
        mDp = c.getResources().getDisplayMetrics().density;
        mCaption = caption;
        for (Paint p : new Paint[] {mTrack, mArc}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(8 * mDp);
        }
        mTrack.setColor(trackColor);
        mArc.setColor(arcColor);
        mValue.setColor(textColor);
        mValue.setTextAlign(Paint.Align.CENTER);
        mValue.setTypeface(Type.headline());
        mValue.setTextSize(20 * mDp);
        mLabel.setColor((textColor & 0x00ffffff) | 0xc0000000);
        mLabel.setTextAlign(Paint.Align.CENTER);
        mLabel.setTypeface(Type.label());
        mLabel.setTextSize(13 * mDp);
    }

    /** fraction 0..1 of the ring, text shown in the middle. */
    public void set(float fraction, String text) {
        mText = text;
        float to = Math.max(0f, Math.min(1f, fraction));
        if (mAnim != null) mAnim.cancel();
        mAnim = Motion.animate(mFraction, to, Motion.SPATIAL, a -> {
            mFraction = Math.max(0f, (float) a.getAnimatedValue());
            invalidate();
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mTravel = ValueAnimator.ofFloat(0f, (float) (2 * Math.PI));
        mTravel.setDuration(2400);
        mTravel.setRepeatCount(ValueAnimator.INFINITE);
        mTravel.setInterpolator(new LinearInterpolator());
        mTravel.addUpdateListener(a -> {
            mPhase = (float) a.getAnimatedValue();
            invalidate();
        });
        mTravel.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mTravel != null) mTravel.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View v, int visibility) {
        super.onVisibilityChanged(v, visibility);
        if (mTravel == null) return;
        if (visibility == VISIBLE && isShown()) {
            if (!mTravel.isStarted()) mTravel.start();
        } else {
            mTravel.cancel();
        }
    }

    @Override
    protected void onMeasure(int w, int h) {
        int size = (int) (96 * mDp);
        setMeasuredDimension(resolveSize(size, w), (int) (size + 24 * mDp));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = Math.min(getWidth(), getHeight() - 24 * mDp);
        float cx = getWidth() / 2f, r = s / 2f - 10 * mDp, cy = s / 2f;
        mOval.set(cx - r, cy - r, cx + r, cy + r);

        float active = SWEEP * mFraction;
        // Gap between the wave and the track, in degrees (round caps included)
        float gap = (float) Math.toDegrees((4 * mDp + mArc.getStrokeWidth()) / r);
        float trackStart = active > 0.5f ? START + active + gap : START;
        float trackSweep = START + SWEEP - trackStart;
        if (trackSweep > 0) canvas.drawArc(mOval, trackStart, trackSweep, false, mTrack);

        if (active > 0.5f) {
            // The wave: amplitude 2dp, about one wave per 18dp of ring
            float amp = 2 * mDp * Math.min(1f, active / 30f);
            double waves = 2 * Math.PI * r / (18 * mDp) / 360.0;
            mWave.reset();
            int steps = Math.max(8, (int) (active * 1.5f));
            for (int i = 0; i <= steps; i++) {
                double deg = START + active * i / steps;
                double rad = Math.toRadians(deg);
                double rr = r + amp * Math.sin(deg * 2 * Math.PI * waves - mPhase);
                float x = (float) (cx + rr * Math.cos(rad)), y = (float) (cy + rr * Math.sin(rad));
                if (i == 0) mWave.moveTo(x, y);
                else mWave.lineTo(x, y);
            }
            canvas.drawPath(mWave, mArc);
        }

        Paint.FontMetrics fm = mValue.getFontMetrics();
        canvas.drawText(mText, cx, cy - (fm.ascent + fm.descent) / 2, mValue);
        canvas.drawText(mCaption, cx, getHeight() - 4 * mDp, mLabel);
    }
}
