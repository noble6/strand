// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;

/**
 * A rounded shape that morphs on its own: corners and color follow the view's
 * pressed and selected states with springs (Material 3 Expressive shape
 * morphing). Put it in a RippleDrawable or use it as a background directly.
 */
// The methods name this class in full: inside a GradientDrawable subclass a
// bare "Shape" means the platform's hidden GradientDrawable.Shape annotation.
public final class Shape extends GradientDrawable {
    private final float[] mRest = new float[4];
    private float[] mSelectedRadii, mPressedRadii;
    private int mColor, mSelectedColor;
    private float mSelT, mPressT;
    private boolean mSelected, mPressed;
    private ValueAnimator mSelAnim, mPressAnim;
    private final float[] mOut = new float[8];

    /** Corners top-left, top-right, bottom-right, bottom-left in pixels. */
    public Shape(int color, float tl, float tr, float br, float bl) {
        mColor = mSelectedColor = color;
        mRest[0] = tl;
        mRest[1] = tr;
        mRest[2] = br;
        mRest[3] = bl;
        apply();
    }

    public Shape(int color, float radius) {
        this(color, radius, radius, radius, radius);
    }

    /** Corner radius while pressed (all corners). */
    public org.strand.engine.Shape pressed(float radius) {
        mPressedRadii = new float[] {radius, radius, radius, radius};
        return this;
    }

    /** Color and corner radius while selected (or checked/activated). */
    public org.strand.engine.Shape selected(int color, float radius) {
        mSelectedColor = color;
        mSelectedRadii = new float[] {radius, radius, radius, radius};
        return this;
    }

    public void setRest(float tl, float tr, float br, float bl) {
        mRest[0] = tl;
        mRest[1] = tr;
        mRest[2] = br;
        mRest[3] = bl;
        apply();
    }

    public void setBaseColor(int color) {
        mColor = color;
        apply();
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean pressed = false, selected = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) pressed = true;
            if (s == android.R.attr.state_selected || s == android.R.attr.state_checked
                    || s == android.R.attr.state_activated) selected = true;
        }
        boolean changed = false;
        if (pressed != mPressed && mPressedRadii != null) {
            mPressed = pressed;
            if (mPressAnim != null) mPressAnim.cancel();
            mPressAnim = Motion.animate(mPressT, pressed ? 1f : 0f, Motion.FAST, a -> {
                mPressT = (float) a.getAnimatedValue();
                apply();
            });
            changed = true;
        }
        if (selected != mSelected) {
            mSelected = selected;
            if (mSelAnim != null) mSelAnim.cancel();
            mSelAnim = Motion.animate(mSelT, selected ? 1f : 0f, Motion.BOUNCY, a -> {
                mSelT = (float) a.getAnimatedValue();
                apply();
            });
            changed = true;
        }
        super.onStateChange(state);
        return changed;
    }

    /** Jump to the current state without animating (for freshly built views). */
    public void settle(boolean selected) {
        mSelected = selected;
        mSelT = selected ? 1f : 0f;
        apply();
    }

    private void apply() {
        for (int i = 0; i < 4; i++) {
            float r = mRest[i];
            if (mSelectedRadii != null) r = Motion.lerp(r, mSelectedRadii[i], mSelT);
            if (mPressedRadii != null) r = Motion.lerp(r, mPressedRadii[i], mPressT);
            r = Math.max(0f, r);
            mOut[2 * i] = mOut[2 * i + 1] = r;
        }
        setCornerRadii(mOut);
        setColor(Motion.lerpColor(mColor, mSelectedColor, mSelT));
    }
}
