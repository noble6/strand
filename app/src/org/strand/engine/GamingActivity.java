// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Game touch, the performance overlay, thermal scenes and game session reports. */
public class GamingActivity extends Activity {
    private LinearLayout mCol;
    private LinearLayout mSessions;
    private SharedPreferences mPrefs;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        mPrefs = getSharedPreferences("strand", MODE_PRIVATE);
        mCol = Ui.page(this, getString(R.string.gaming_title), getString(R.string.gaming_summary));
        new Thread(() -> {
            StrandClient.Reply r = StrandClient.call("status");
            Map<String, String> st = r != null && r.ok ? r.map() : java.util.Collections.emptyMap();
            runOnUiThread(() -> build(st));
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mSessions != null) loadSessions();
    }

    private void build(Map<String, String> st) {
        if (st.isEmpty()) {
            mCol.addView(Ui.card(this, getString(R.string.daemon_down), null));
            return;
        }
        if ("1".equals(st.get("touch_supported"))) {
            mCol.addView(Ui.section(this, getString(R.string.touch_title)));
            LinearLayout card = Ui.card(this, getString(R.string.touch_mode_title),
                    getString(R.string.touch_mode_desc));
            String mode = st.getOrDefault("touch_mode", "games");
            card.addView(chips(new String[] {"games", "all", "off"},
                    new int[] {R.string.touch_games, R.string.touch_all, R.string.touch_off},
                    mode, v -> StrandClient.async("touch " + v, null)));
            mCol.addView(card);
            LinearLayout edge = Ui.card(this, getString(R.string.touch_edge_title),
                    getString(R.string.touch_edge_desc));
            edge.addView(chips(new String[] {"-1", "0", "1", "2", "3"},
                    new int[] {R.string.touch_edge_default, R.string.touch_edge_off,
                            R.string.touch_edge_low, R.string.touch_edge_mid,
                            R.string.touch_edge_high},
                    st.getOrDefault("touch_edge", "-1"),
                    v -> StrandClient.async("touch edge " + v, null)));
            mCol.addView(edge);
        }

        mCol.addView(Ui.section(this, getString(R.string.overlay_title)));
        LinearLayout ov = Ui.card(this, getString(R.string.overlay_show),
                getString(R.string.overlay_desc));
        ov.addView(chips(new String[] {"off", "games", "always"},
                new int[] {R.string.overlay_off, R.string.overlay_games, R.string.overlay_always},
                mPrefs.getString(GameMonitor.PREF_OVERLAY, "off"), v -> {
                    mPrefs.edit().putString(GameMonitor.PREF_OVERLAY, v).apply();
                    GameMonitor.get(this).kick();
                    OverlayTileService.requestUpdate(this);
                }));
        mCol.addView(ov);

        if ("1".equals(st.get("scenes_supported"))) {
            mCol.addView(Ui.section(this, getString(R.string.scenes_title)));
            Ui.Group g = new Ui.Group(this);
            g.addView(Ui.row(this, R.drawable.ic_thermo, getString(R.string.scenes_row),
                    getString(R.string.scenes_desc), null, null));
            mCol.addView(g);
        }

        mCol.addView(Ui.section(this, getString(R.string.sessions_title)));
        Ui.Group rec = new Ui.Group(this);
        M3Switch sw = Ui.toggle(this, mPrefs.getBoolean(GameMonitor.PREF_SESSIONS, true));
        sw.setOnCheckedChangeListener((b, on) -> {
            mPrefs.edit().putBoolean(GameMonitor.PREF_SESSIONS, on).apply();
            GameMonitor.get(this).kick();
        });
        rec.addView(Ui.row(this, R.drawable.ic_chart, getString(R.string.sessions_record),
                getString(R.string.sessions_record_desc), sw, null));
        mCol.addView(rec);
        mSessions = new Ui.Group(this);
        mCol.addView(mSessions);
        loadSessions();
    }

    private void loadSessions() {
        new Thread(() -> {
            List<SessionStore.Session> list = SessionStore.load(this);
            runOnUiThread(() -> {
                mSessions.removeAllViews();
                if (list.isEmpty()) {
                    mSessions.addView(Ui.row(this, 0, getString(R.string.sessions_empty), null,
                            null, null));
                    return;
                }
                for (SessionStore.Session s : list) {
                    String sub = getString(R.string.sessions_row,
                            DateUtils.formatElapsedTime(s.seconds),
                            Float.isNaN(s.avgFps) ? "--"
                                    : String.format(Locale.getDefault(), "%.0f", s.avgFps),
                            DateUtils.getRelativeTimeSpanString(s.start));
                    mSessions.addView(Ui.row(this, R.drawable.ic_game, label(s.pkg), sub, null,
                            v -> startActivity(new Intent(this, SessionActivity.class)
                                    .putExtra("file", s.file))));
                }
            });
        }).start();
    }

    String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    interface Pick {
        void picked(String value);
    }

    /** A row of chips, one selected; scrolls sideways when it doesn't fit. */
    private View chips(String[] values, int[] labels, String selected, Pick pick) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, Ui.dp(this, 16), 0, 0);
        List<TextView> all = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            String v = values[i];
            TextView chip = Ui.chip(this, getString(labels[i]), v.equals(selected), null);
            chip.setOnClickListener(x -> {
                for (TextView t : all) Ui.setChip(t, t == x);
                pick.picked(v);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(Ui.dp(this, 8));
            row.addView(chip, lp);
            all.add(chip);
        }
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.addView(row);
        return sv;
    }
}
