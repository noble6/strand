// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.Locale;

/**
 * The floating performance readout. Drag it anywhere; a tap switches
 * between FPS only and the full readout. It is a trusted system overlay,
 * so it stays above games and never blocks touches to the app below.
 */
final class OverlayWindow {
    interface OnModeChanged {
        void changed(boolean full);
    }

    // WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY (hidden; Strand
    // is a platform app). Falls back to an app overlay.
    private static final int TYPE_SECURE_SYSTEM_OVERLAY = 2015;

    private final Context mContext;
    private final WindowManager mWm;
    private final TextView mText;
    private final WindowManager.LayoutParams mLp;
    private final SharedPreferences mPrefs;
    private final OnModeChanged mListener;
    private boolean mFull;
    private GameMonitor.Readout mLast;

    OverlayWindow(Context c, boolean full, OnModeChanged l) {
        mContext = c;
        mFull = full;
        mListener = l;
        mWm = c.getSystemService(WindowManager.class);
        mPrefs = c.getSharedPreferences("strand", Context.MODE_PRIVATE);
        mText = new TextView(c);
        mText.setTextColor(0xffffffff);
        mText.setTextSize(12);
        mText.setTypeface(Ui.font(500));
        mText.setLineSpacing(0, 1.1f);
        int p = Ui.dp(c, 8);
        mText.setPadding(p + Ui.dp(c, 2), p, p + Ui.dp(c, 2), p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x99000000);
        bg.setCornerRadius(Ui.dp(c, 12));
        mText.setBackground(bg);
        mText.setText("-- FPS");

        mLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                TYPE_SECURE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        mLp.gravity = Gravity.TOP | Gravity.START;
        mLp.x = mPrefs.getInt("overlay_x", Ui.dp(c, 16));
        mLp.y = mPrefs.getInt("overlay_y", Ui.dp(c, 48));
        mLp.setTitle("StrandOverlay");
        mText.setOnTouchListener(new Drag());
    }

    boolean attach() {
        try {
            mWm.addView(mText, mLp);
            return true;
        } catch (RuntimeException e) {
            mLp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
            try {
                mWm.addView(mText, mLp);
                return true;
            } catch (RuntimeException e2) {
                return false;
            }
        }
    }

    void detach() {
        try {
            mWm.removeView(mText);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    void show(GameMonitor.Readout r) {
        mLast = r;
        StringBuilder b = new StringBuilder();
        b.append(Float.isNaN(r.fps) ? "--" : String.format(Locale.ROOT, "%.0f", r.fps))
                .append(" FPS");
        if (mFull) {
            b.append('\n').append("CPU ").append(pct(r.cpuLoad));
            if (!Float.isNaN(r.cpuGhz)) b.append(String.format(Locale.ROOT, "  %.2f GHz", r.cpuGhz));
            b.append('\n').append("GPU ").append(pct(r.gpuLoad));
            if (!Float.isNaN(r.gpuMhz)) b.append(String.format(Locale.ROOT, "  %.0f MHz", r.gpuMhz));
            b.append('\n').append("CPU ").append(temp(r.cpuTemp))
                    .append("  BAT ").append(temp(r.batTemp));
            b.append('\n').append("RAM ").append(pct(r.ramPct));
        }
        mText.setText(b);
    }

    private static String pct(float v) {
        return Float.isNaN(v) ? "--" : String.format(Locale.ROOT, "%.0f%%", v);
    }

    private static String temp(float v) {
        return Float.isNaN(v) ? "--" : String.format(Locale.ROOT, "%.0f°", v);
    }

    private final class Drag implements View.OnTouchListener {
        private float mDownX, mDownY;
        private int mStartX, mStartY;
        private boolean mMoved;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDownX = e.getRawX();
                    mDownY = e.getRawY();
                    mStartX = mLp.x;
                    mStartY = mLp.y;
                    mMoved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - mDownX, dy = e.getRawY() - mDownY;
                    if (Math.abs(dx) + Math.abs(dy) > Ui.dp(mContext, 6)) mMoved = true;
                    if (mMoved) {
                        mLp.x = mStartX + (int) dx;
                        mLp.y = mStartY + (int) dy;
                        try {
                            mWm.updateViewLayout(mText, mLp);
                        } catch (RuntimeException ignored) {
                            // detached meanwhile
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (mMoved) {
                        mPrefs.edit().putInt("overlay_x", mLp.x).putInt("overlay_y", mLp.y).apply();
                    } else {
                        mFull = !mFull;
                        mListener.changed(mFull);
                        if (mLast != null) show(mLast);
                    }
                    return true;
                default:
                    return false;
            }
        }
    }
}
