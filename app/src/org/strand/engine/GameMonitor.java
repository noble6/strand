// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;

import java.util.Map;

/**
 * Runs in the persistent process: shows the performance overlay and
 * records game sessions. It asks strandd every few seconds which app is in
 * front, and once a second for the sensors while the overlay is up or a
 * game is being recorded. Nothing runs while the screen is off.
 */
final class GameMonitor {
    static final String PREF_OVERLAY = "overlay_mode";      // off, games, always
    static final String PREF_OVERLAY_FULL = "overlay_full"; // full readout or FPS only
    static final String PREF_SESSIONS = "record_sessions";

    private static GameMonitor sInstance;

    private final Context mContext;
    private final Handler mWorker;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final SharedPreferences mPrefs;
    private OverlayWindow mOverlay;
    private volatile boolean mTile;    // overlay from the quick settings tile, until it's off
    private volatile boolean mScreenOn = true;
    private SessionStore.Recorder mRecorder;

    private GameMonitor(Context c) {
        mContext = c.getApplicationContext();
        mPrefs = mContext.getSharedPreferences("strand", Context.MODE_PRIVATE);
        HandlerThread t = new HandlerThread("strand-games");
        t.start();
        mWorker = new Handler(t.getLooper());
    }

    static synchronized GameMonitor get(Context c) {
        if (sInstance == null) sInstance = new GameMonitor(c);
        return sInstance;
    }

    void start() {
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                mScreenOn = Intent.ACTION_SCREEN_ON.equals(i.getAction());
                kick();
            }
        }, f, Context.RECEIVER_NOT_EXPORTED);
        mScreenOn = mContext.getSystemService(PowerManager.class).isInteractive();
        kick();
    }

    /** Settings changed: look again now. */
    void kick() {
        mWorker.removeCallbacks(mLoop);
        mWorker.post(mLoop);
    }

    boolean tileOverlay() {
        return mTile;
    }

    void setTileOverlay(boolean on) {
        mTile = on;
        kick();
    }

    private String mode() {
        return mPrefs.getString(PREF_OVERLAY, "off");
    }

    private final Runnable mLoop = new Runnable() {
        @Override
        public void run() {
            long next = step();
            if (next > 0) mWorker.postDelayed(this, next);
        }
    };

    /** One look; returns the delay to the next one, 0 to stop until kicked. */
    private long step() {
        String mode = mode();
        boolean sessions = mPrefs.getBoolean(PREF_SESSIONS, true);
        if (!mScreenOn) {
            finishSession();
            showOverlay(false);
            return 0;
        }
        if (!mTile && "off".equals(mode) && !sessions) {
            showOverlay(false);
            return 0;
        }
        StrandClient.Reply st = StrandClient.call("status");
        if (st == null || !st.ok) {
            showOverlay(false);
            return 5000;
        }
        Map<String, String> s = st.map();
        boolean game = "1".equals(s.get("game_in_front"));
        String top = s.getOrDefault("top_app", "-");
        boolean overlay = mTile || "always".equals(mode) || ("games".equals(mode) && game);
        boolean record = sessions && game;

        if (mRecorder != null && (!record || !mRecorder.pkg.equals(top))) finishSession();
        if (record && mRecorder == null) {
            mRecorder = new SessionStore.Recorder(top, s.getOrDefault("effective", "?"));
        }
        showOverlay(overlay);
        if (!overlay && mRecorder == null) return 3000;

        StrandClient.Reply stats = StrandClient.call("stats");
        if (stats != null && stats.ok) {
            Map<String, String> m = stats.map();
            Readout r = Readout.from(mContext, m);
            if (mRecorder != null) mRecorder.add(r);
            if (overlay) mMain.post(() -> {
                if (mOverlay != null) mOverlay.show(r);
            });
        }
        return 1000;
    }

    private void finishSession() {
        if (mRecorder == null) return;
        SessionStore.save(mContext, mRecorder);
        mRecorder = null;
    }

    private void showOverlay(boolean on) {
        mMain.post(() -> {
            if (on && mOverlay == null) {
                mOverlay = new OverlayWindow(mContext,
                        mPrefs.getBoolean(PREF_OVERLAY_FULL, true),
                        full -> mPrefs.edit().putBoolean(PREF_OVERLAY_FULL, full).apply());
                if (!mOverlay.attach()) mOverlay = null;
            } else if (!on && mOverlay != null) {
                mOverlay.detach();
                mOverlay = null;
            }
        });
    }

    /** One second of sensor values, from strandd's stats. */
    static final class Readout {
        float fps = Float.NaN, cpuLoad = Float.NaN, cpuTemp = Float.NaN, batTemp = Float.NaN,
                gpuLoad = Float.NaN, gpuMhz = Float.NaN, cpuGhz = Float.NaN, ramPct = Float.NaN;

        static Readout from(Context c, Map<String, String> m) {
            Readout r = new Readout();
            r.fps = num(m.get("fps"));
            r.cpuLoad = num(m.get("cpu_load_pct"));
            r.cpuTemp = num(m.get("cpu_temp"));
            if (r.cpuTemp > 1000) r.cpuTemp /= 1000f;
            r.batTemp = num(m.get("battery_temp_dc"));
            if (!Float.isNaN(r.batTemp)) r.batTemp /= 10f;
            r.gpuLoad = num(m.get("gpu_busy_pct"));
            r.gpuMhz = num(m.get("gpu_freq_mhz"));
            float maxKhz = Float.NaN;
            for (Map.Entry<String, String> e : m.entrySet()) {
                String k = e.getKey();
                if (k.startsWith("cpu_policy") && k.endsWith("_cur")) {
                    float v = num(e.getValue());
                    if (!Float.isNaN(v) && (Float.isNaN(maxKhz) || v > maxKhz)) maxKhz = v;
                }
            }
            r.cpuGhz = maxKhz / 1e6f;
            float total = num(m.get("mem_MemTotal_kb")), avail = num(m.get("mem_MemAvailable_kb"));
            if (total > 0) r.ramPct = 100f * (1f - avail / total);
            return r;
        }

        static float num(String s) {
            if (s == null) return Float.NaN;
            try {
                return Float.parseFloat(s.trim());
            } catch (NumberFormatException e) {
                return Float.NaN;
            }
        }
    }
}
