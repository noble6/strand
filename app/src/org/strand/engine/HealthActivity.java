// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.Map;

public class HealthActivity extends Activity {

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private TextView mStorage, mBattery, mBatteryTemp;
    private RingGauge mStorageRing, mBatteryRing;
    private TextView mOptStatus, mStorageStatus, mCacheStatus;
    private TextView mVoltage, mUptime, mDeepSleep, mZram;
    private boolean mResumed;

    private final Runnable mPoll = new Runnable() {
        @Override
        public void run() {
            refresh();
            if (mResumed) mHandler.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout col = Ui.page(this, getString(R.string.health_title),
                getString(R.string.health_summary));

        // Hero: storage and battery health at a glance
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(Ui.rounded(this, R.color.primary_container, 32));
        int hp = Ui.dp(this, 20);
        hero.setPadding(hp, hp, hp, hp);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 12);
        hero.setLayoutParams(hlp);
        LinearLayout rings = new LinearLayout(this);
        rings.setOrientation(LinearLayout.HORIZONTAL);
        int track = (Theme.color(this, R.color.on_primary_container) & 0x00ffffff) | 0x26000000;
        int txt = Theme.color(this, R.color.on_primary_container);
        mStorageRing = new RingGauge(this, getString(R.string.health_storage),
                Theme.color(this, R.color.accent), track, txt);
        mBatteryRing = new RingGauge(this, getString(R.string.health_battery),
                Theme.color(this, R.color.tertiary), track, txt);
        rings.addView(mStorageRing, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        rings.addView(mBatteryRing, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        hero.addView(rings);
        mStorage = Ui.text(this, "", 14, R.color.on_primary_container);
        mStorage.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), 0, 0);
        hero.addView(mStorage);
        mBattery = Ui.text(this, "", 14, R.color.on_primary_container);
        mBattery.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), 0, 0);
        hero.addView(mBattery);
        mBatteryTemp = Ui.text(this, "", 14, R.color.on_primary_container);
        mBatteryTemp.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), 0, 0);
        mBatteryTemp.setAlpha(0.8f);
        hero.addView(mBatteryTemp);
        col.addView(hero);

        col.addView(Ui.section(this, getString(R.string.health_system)));
        Ui.Group sys = new Ui.Group(this);
        mVoltage = value();
        mUptime = value();
        mDeepSleep = value();
        mZram = value();
        sys.addView(Ui.row(this, 0, getString(R.string.health_voltage), null, mVoltage, null));
        sys.addView(Ui.row(this, 0, getString(R.string.health_uptime), null, mUptime, null));
        sys.addView(Ui.row(this, 0, getString(R.string.health_deep_sleep),
                getString(R.string.health_deep_sleep_desc), mDeepSleep, null));
        sys.addView(Ui.row(this, 0, getString(R.string.health_zram), null, mZram, null));
        sys.addView(Ui.row(this, 0, getString(R.string.health_kernel),
                System.getProperty("os.version", "?"), null, null));
        col.addView(sys);

        col.addView(Ui.section(this, getString(R.string.health_maintenance)));
        TextView note = Ui.text(this, getString(R.string.health_android_note), 14, R.color.text_dim);
        note.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), Ui.dp(this, 12));
        note.setLineSpacing(0, 1.1f);
        col.addView(note);

        LinearLayout opt = action(R.drawable.ic_rocket, R.string.health_optimize,
                R.string.health_optimize_desc);
        mOptStatus = status(opt);
        opt.addView(Ui.button(this, getString(R.string.health_run),
                v -> send("optimize", mOptStatus)));
        col.addView(opt);

        LinearLayout storage = action(R.drawable.ic_storage, R.string.health_storage_maint,
                R.string.health_storage_maint_desc);
        mStorageStatus = status(storage);
        storage.addView(Ui.tonalButton(this, getString(R.string.health_run),
                v -> storageMaintenance()));
        col.addView(storage);

        LinearLayout cache = action(R.drawable.ic_clean, R.string.health_cache,
                R.string.health_cache_desc);
        mCacheStatus = status(cache);
        cache.addView(Ui.tonalButton(this, getString(R.string.health_run), v ->
                new AlertDialog.Builder(this)
                        .setMessage(R.string.health_cache_confirm)
                        .setPositiveButton(R.string.ok, (d, w) -> send("clearcache", mCacheStatus))
                        .setNegativeButton(R.string.cancel, null)
                        .show()));
        col.addView(cache);
    }

    /**
     * Android's own idle maintenance, now: vold trims the storage and runs
     * f2fs GC (StorageManager.runIdleMaintenance, a system API; Strand runs
     * as the system user).
     */
    private void storageMaintenance() {
        mStorageStatus.setVisibility(View.VISIBLE);
        mStorageStatus.setText(R.string.health_queued);
        new Thread(() -> {
            boolean ok;
            try {
                Class<?> sm = Class.forName("android.os.ServiceManager");
                Object binder = sm.getMethod("getService", String.class).invoke(null, "mount");
                Class<?> stub = Class.forName("android.os.storage.IStorageManager$Stub");
                Object ism = stub.getMethod("asInterface", android.os.IBinder.class)
                        .invoke(null, binder);
                ism.getClass().getMethod("runIdleMaintenance").invoke(ism);
                ok = true;
            } catch (Throwable t) {
                ok = false;
            }
            final boolean done = ok;
            runOnUiThread(() -> mStorageStatus.setText(done ? R.string.health_storage_maint_started
                    : R.string.health_failed));
        }).start();
    }

    private TextView value() {
        return Ui.text(this, "--", 16, R.color.accent, 500);
    }

    /** Uptime, the share of it spent in deep sleep, and zram compression. */
    private void showSystem(Map<String, String> stats) {
        long up = android.os.SystemClock.elapsedRealtime();
        long awake = android.os.SystemClock.uptimeMillis();
        mUptime.setText(android.text.format.DateUtils.formatElapsedTime(up / 1000));
        if (up > 0) mDeepSleep.setText(Math.round(100.0 * (up - awake) / up) + "%");
        if (stats != null) {
            long orig = MainActivity.parse(stats.get("zram_orig"));
            long compr = MainActivity.parse(stats.get("zram_compr"));
            if (orig > 0 && compr > 0) {
                mZram.setText(getString(R.string.health_zram_value, Ui.bytes(orig),
                        (double) orig / compr));
            } else if (orig == 0) {
                mZram.setText(R.string.health_zram_empty);
            }
        }
    }

    /** Maintenance card: icon badge and title on one line, the explanation below. */
    private LinearLayout action(int icon, int title, int desc) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.rounded(this, R.color.surface, 28));
        int p = Ui.dp(this, 20);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 8);
        c.setLayoutParams(lp);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView b = Ui.badge(this, icon, R.color.secondary_container,
                R.color.on_secondary_container, 40);
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginEnd(Ui.dp(this, 14));
        head.addView(b);
        head.addView(Ui.text(this, getString(title), 18, R.color.text, 500));
        c.addView(head);
        TextView d = Ui.text(this, getString(desc), 14, R.color.text_dim);
        d.setPadding(0, Ui.dp(this, 12), 0, 0);
        d.setLineSpacing(0, 1.1f);
        c.addView(d);
        return c;
    }

    private TextView status(LinearLayout card) {
        TextView t = Ui.text(this, "", 13, R.color.accent);
        t.setPadding(0, Ui.dp(this, 6), 0, 0);
        t.setVisibility(View.GONE);
        card.addView(t);
        return t;
    }

    private void send(String cmd, TextView status) {
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.health_queued);
        StrandClient.async(cmd, r -> {
            if (r == null) status.setText(R.string.daemon_down);
            else if (!r.ok) status.setText(r.message);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        mResumed = true;
        mHandler.post(mPoll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        mResumed = false;
        mHandler.removeCallbacks(mPoll);
    }

    private void refresh() {
        new Thread(() -> {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            long free = fs.getAvailableBytes(), total = fs.getTotalBytes();
            StrandClient.Reply st = StrandClient.call("stats");
            StrandClient.Reply status = StrandClient.call("status");
            runOnUiThread(() -> {
                mStorage.setText(getString(R.string.health_storage_value, Ui.bytes(free),
                        Ui.bytes(total)));
                if (total > 0) {
                    float used = 1f - free / (float) total;
                    mStorageRing.set(used, Math.round(used * 100) + "%");
                }
                showBattery();
                showSystem(st != null && st.ok ? st.map() : null);
                if (status != null) showJobs(status.map());
            });
        }).start();
    }

    /** BATTERY_PROPERTY_STATE_OF_HEALTH (system API): capacity left in %, from the health HAL. */
    private static final int PROPERTY_STATE_OF_HEALTH = 10;

    /**
     * Battery from Android, not from strandd (platform domains may not read battery sysfs):
     * health from the health HAL, cycle count, level and temperature from the battery
     * broadcast.
     */
    private void showBattery() {
        android.content.Intent b = registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        android.os.BatteryManager bm = getSystemService(android.os.BatteryManager.class);
        int health = -1;
        try {
            health = bm.getIntProperty(PROPERTY_STATE_OF_HEALTH);
        } catch (RuntimeException e) {
            // No health HAL support or no permission: fall back to the level
        }
        int cycles = b == null ? -1 : b.getIntExtra("android.os.extra.CYCLE_COUNT", -1);
        int level = b == null ? -1 : b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
        int scale = b == null ? 100 : b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
        int pct = level >= 0 && scale > 0 ? Math.round(100f * level / scale) : -1;
        String cyc = cycles >= 0 ? String.valueOf(cycles) : "?";
        if (health > 0 && health <= 100) {
            mBattery.setText(getString(R.string.health_battery_value, health, cyc));
            mBatteryRing.set(health / 100f, health + "%");
        } else if (pct >= 0) {
            mBattery.setText(getString(R.string.health_battery_level, pct, cyc));
            mBatteryRing.set(pct / 100f, pct + "%");
        }
        int temp = b == null ? Integer.MIN_VALUE
                : b.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        int mv = b == null ? -1 : b.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, -1);
        if (mv > 0) mVoltage.setText(String.format(Locale.getDefault(), "%.2f V", mv / 1000.0));
        if (temp != Integer.MIN_VALUE) {
            mBatteryTemp.setText(getString(R.string.health_battery_temp, temp / 10.0));
        }
    }

    private void showJobs(Map<String, String> s) {
        String busy = s.getOrDefault("maint", "idle");
        line(mOptStatus, busy.equals("optimize") ? busy : null, s.get("last_optimize"));
        line(mCacheStatus, busy.equals("clearcache") ? busy : null, s.get("last_clearcache"));
    }

    private void line(TextView t, String busy, String last) {
        if (busy != null) {
            t.setVisibility(View.VISIBLE);
            t.setText(getString(R.string.health_busy, busy));
        } else if (last != null && !last.equals("never")) {
            t.setVisibility(View.VISIBLE);
            t.setText(getString(R.string.health_last, pretty(last)));
        }
    }

    /** "rc 0 free 1 -> 2" -> "freed ...", "rc 0" -> "done" */
    private static String pretty(String last) {
        String[] w = last.split(" ");
        if (w.length == 2 && w[0].equals("rc")) return w[1].equals("0") ? "done" : "failed (" + w[1] + ")";
        if (w.length >= 6 && w[0].equals("rc") && w[2].equals("free")) {
            long freed = MainActivity.parse(w[5]) - MainActivity.parse(w[3]);
            return "freed " + Ui.bytes(Math.max(0, freed));
        }
        return last.toLowerCase(Locale.ROOT);
    }
}
