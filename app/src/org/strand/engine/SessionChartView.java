// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.Locale;

/** A whole game session: FPS as a line, CPU temperature shaded behind it. */
final class SessionChartView extends View {
    private final float[] mFps, mTemp;
    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGrid = new Paint();
    private final Paint mLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();

    SessionChartView(Context c, float[] fps, float[] temp) {
        super(c);
        mFps = fps;
        mTemp = temp;
        mLine.setStyle(Paint.Style.STROKE);
        mLine.setStrokeWidth(Ui.dp(c, 2));
        mLine.setStrokeJoin(Paint.Join.ROUND);
        mLine.setColor(Theme.color(c, R.color.accent));
        int warn = Theme.color(c, R.color.warn);
        mFill.setColor((warn & 0x00ffffff) | 0x38000000);
        mGrid.setColor(Theme.color(c, R.color.graph_grid));
        mLabel.setColor(Theme.color(c, R.color.text_dim));
        mLabel.setTextSize(Ui.dp(c, 11));
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 180));
    }

    private static float max(float[] v, float floor) {
        float m = floor;
        for (float x : v) if (!Float.isNaN(x)) m = Math.max(m, x);
        return m;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), top = Ui.dp(getContext(), 16);
        for (int i = 0; i <= 3; i++) {
            float y = top + (h - top) * i / 3f;
            canvas.drawLine(0, y, w, y, mGrid);
        }
        int n = mFps.length;
        if (n < 2) return;
        float fpsMax = max(mFps, 30) * 1.1f, tempMax = Math.max(60, max(mTemp, 0) * 1.1f);
        canvas.drawText(String.format(Locale.getDefault(), "%.0f FPS", fpsMax), 0,
                top - Ui.dp(getContext(), 4), mLabel);
        float step = w / (n - 1);
        // Temperature area
        mPath.reset();
        mPath.moveTo(0, h);
        for (int i = 0; i < n; i++) {
            float t = i < mTemp.length && !Float.isNaN(mTemp[i]) ? mTemp[i] : 0;
            mPath.lineTo(i * step, h - (h - top) * Math.min(1f, t / tempMax));
        }
        mPath.lineTo(w, h);
        mPath.close();
        canvas.drawPath(mPath, mFill);
        // FPS line, broken where there was no reading
        mPath.reset();
        boolean pen = false;
        for (int i = 0; i < n; i++) {
            if (Float.isNaN(mFps[i])) {
                pen = false;
                continue;
            }
            float x = i * step, y = h - (h - top) * Math.min(1f, mFps[i] / fpsMax);
            if (pen) mPath.lineTo(x, y);
            else mPath.moveTo(x, y);
            pen = true;
        }
        canvas.drawPath(mPath, mLine);
    }
}
