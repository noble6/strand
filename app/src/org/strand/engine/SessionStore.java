// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Game session reports: one sample a second, the last 20 sessions of a minute or more. */
final class SessionStore {
    static final int KEEP = 20;
    static final int MIN_SECONDS = 60;

    private SessionStore() {}

    /** Collects samples while a game is in front. */
    static final class Recorder {
        final String pkg, profile;
        final long start = System.currentTimeMillis();
        final List<float[]> samples = new ArrayList<>();  // fps, cpu temp, battery temp, cpu load

        Recorder(String pkg, String profile) {
            this.pkg = pkg;
            this.profile = profile;
        }

        void add(GameMonitor.Readout r) {
            samples.add(new float[] {r.fps, r.cpuTemp, r.batTemp, r.cpuLoad});
        }
    }

    /** A saved session with its figures worked out. */
    static final class Session {
        String file, pkg, profile;
        long start;
        int seconds;
        float[] fps, cpuTemp, batTemp;
        float avgFps = Float.NaN, lowFps = Float.NaN, peakCpu = Float.NaN, peakBat = Float.NaN;

        void compute() {
            avgFps = mean(fps);
            float[] sorted = finite(fps);
            if (sorted.length > 0) {
                Arrays.sort(sorted);
                // 1% low: the mean of the slowest 1% of seconds
                int n = Math.max(1, sorted.length / 100);
                float sum = 0;
                for (int i = 0; i < n; i++) sum += sorted[i];
                lowFps = sum / n;
            }
            peakCpu = max(cpuTemp);
            peakBat = max(batTemp);
        }
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "sessions");
        d.mkdirs();
        return d;
    }

    static void save(Context c, Recorder r) {
        if (r.samples.size() < MIN_SECONDS) return;
        try {
            JSONObject o = new JSONObject();
            o.put("pkg", r.pkg);
            o.put("profile", r.profile);
            o.put("start", r.start);
            JSONArray fps = new JSONArray(), cpu = new JSONArray(), bat = new JSONArray();
            for (float[] s : r.samples) {
                fps.put(json(s[0]));
                cpu.put(json(s[1]));
                bat.put(json(s[2]));
            }
            o.put("fps", fps);
            o.put("cpu_temp", cpu);
            o.put("bat_temp", bat);
            File f = new File(dir(c), r.start + ".json");
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(o.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (JSONException | IOException e) {
            return;
        }
        File[] all = sortedFiles(c);
        for (int i = KEEP; i < all.length; i++) all[i].delete();
    }

    private static Object json(float v) {
        return Float.isNaN(v) ? JSONObject.NULL : (Object) (double) v;
    }

    /** Newest first. */
    private static File[] sortedFiles(Context c) {
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".json"));
        if (fs == null) return new File[0];
        Arrays.sort(fs, (a, b) -> b.getName().compareTo(a.getName()));
        return fs;
    }

    static List<Session> load(Context c) {
        List<Session> out = new ArrayList<>();
        for (File f : sortedFiles(c)) {
            Session s = read(f);
            if (s != null) out.add(s);
        }
        return out;
    }

    static Session load(Context c, String file) {
        return read(new File(dir(c), file));
    }

    static void delete(Context c, String file) {
        new File(dir(c), file).delete();
    }

    private static Session read(File f) {
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()),
                    StandardCharsets.UTF_8));
            Session s = new Session();
            s.file = f.getName();
            s.pkg = o.getString("pkg");
            s.profile = o.optString("profile", "?");
            s.start = o.getLong("start");
            s.fps = floats(o.getJSONArray("fps"));
            s.cpuTemp = floats(o.getJSONArray("cpu_temp"));
            s.batTemp = floats(o.getJSONArray("bat_temp"));
            s.seconds = s.fps.length;
            s.compute();
            return s;
        } catch (JSONException | IOException e) {
            return null;
        }
    }

    private static float[] floats(JSONArray a) {
        float[] out = new float[a.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.isNull(i) ? Float.NaN : (float) a.optDouble(i, Double.NaN);
        }
        return out;
    }

    private static float[] finite(float[] v) {
        int n = 0;
        for (float x : v) if (!Float.isNaN(x)) n++;
        float[] out = new float[n];
        int k = 0;
        for (float x : v) if (!Float.isNaN(x)) out[k++] = x;
        return out;
    }

    private static float mean(float[] v) {
        float[] f = finite(v);
        if (f.length == 0) return Float.NaN;
        float sum = 0;
        for (float x : f) sum += x;
        return sum / f.length;
    }

    private static float max(float[] v) {
        float m = Float.NaN;
        for (float x : v) if (!Float.isNaN(x) && (Float.isNaN(m) || x > m)) m = x;
        return m;
    }
}
