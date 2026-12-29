// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.Locale;

/** One game session: the figures and the FPS / temperature chart. */
public class SessionActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String file = getIntent().getStringExtra("file");
        SessionStore.Session s = file == null ? null : SessionStore.load(this, file);
        if (s == null) {
            finish();
            return;
        }
        String when = DateFormat.getMediumDateFormat(this).format(s.start) + " "
                + DateFormat.getTimeFormat(this).format(s.start);
        LinearLayout col = Ui.page(this, label(s.pkg), when);

        LinearLayout chart = Ui.card(this, getString(R.string.sessions_chart),
                getString(R.string.sessions_chart_desc));
        SessionChartView cv = new SessionChartView(this, s.fps, s.cpuTemp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 16);
        chart.addView(cv, lp);
        col.addView(chart);

        Ui.Group g = new Ui.Group(this);
        g.addView(fact(R.string.sessions_avg_fps, fps(s.avgFps)));
        g.addView(fact(R.string.sessions_low_fps, fps(s.lowFps)));
        g.addView(fact(R.string.sessions_duration, DateUtils.formatElapsedTime(s.seconds)));
        g.addView(fact(R.string.sessions_peak_cpu, temp(s.peakCpu)));
        g.addView(fact(R.string.sessions_peak_bat, temp(s.peakBat)));
        g.addView(fact(R.string.sessions_profile, s.profile.isEmpty() ? "?"
                : Character.toUpperCase(s.profile.charAt(0)) + s.profile.substring(1)));
        col.addView(g);

        col.addView(Ui.tonalButton(this, getString(R.string.sessions_delete), v ->
                new AlertDialog.Builder(this)
                        .setMessage(R.string.sessions_delete_confirm)
                        .setPositiveButton(R.string.ok, (d, w) -> {
                            SessionStore.delete(this, file);
                            finish();
                        })
                        .setNegativeButton(R.string.cancel, null)
                        .show()));
    }

    private LinearLayout fact(int title, String value) {
        return Ui.row(this, 0, getString(title), null,
                Ui.text(this, value, 16, R.color.accent, 500), null);
    }

    private static String fps(float v) {
        return Float.isNaN(v) ? "--" : String.format(Locale.getDefault(), "%.0f", v);
    }

    private static String temp(float v) {
        return Float.isNaN(v) ? "--" : String.format(Locale.getDefault(), "%.1f °C", v);
    }

    private String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }
}
