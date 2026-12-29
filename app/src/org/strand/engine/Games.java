// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tells strandd which installed apps are games (auto gaming profile, game
 * touch) and which kind the others are, for the vendor thermal scenes:
 * video, navigation, streaming from the app category Android has, camera,
 * browser and call apps from the intents they handle.
 */
final class Games {
    private Games() {}

    static void start(Context c) {
        sync(c);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        c.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent i) {
                sync(ctx);
            }
        }, f, Context.RECEIVER_EXPORTED);
    }

    @SuppressWarnings("deprecation") // FLAG_IS_GAME: older games only set this
    static List<String> installed(Context c) {
        List<String> out = new ArrayList<>();
        for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(
                PackageManager.MATCH_ALL)) {
            if (ai.category == ApplicationInfo.CATEGORY_GAME
                    || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0) {
                out.add(ai.packageName);
            }
        }
        return out;
    }

    private static Set<String> handlers(PackageManager pm, Intent intent) {
        Set<String> out = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)) {
            out.add(ri.activityInfo.packageName);
        }
        return out;
    }

    /** Scene name -> packages. Games are left out (strandd knows them). */
    static Map<String, List<String>> scenes(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> cameras = handlers(pm, new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        cameras.addAll(handlers(pm, new Intent(MediaStore.ACTION_IMAGE_CAPTURE)));
        Set<String> browsers = handlers(pm, new Intent(Intent.ACTION_VIEW,
                Uri.parse("http://example.com")).addCategory(Intent.CATEGORY_BROWSABLE));
        Set<String> dialers = handlers(pm, new Intent(Intent.ACTION_DIAL));
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String s : new String[] {"camera", "call", "navigation", "video", "streaming",
                "browser"}) {
            out.put(s, new ArrayList<>());
        }
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            String p = ai.packageName;
            String scene = null;
            if (ai.category == ApplicationInfo.CATEGORY_GAME) continue;
            if (cameras.contains(p)) scene = "camera";
            else if (dialers.contains(p)) scene = "call";
            else if (ai.category == ApplicationInfo.CATEGORY_MAPS) scene = "navigation";
            else if (ai.category == ApplicationInfo.CATEGORY_VIDEO) scene = "video";
            else if (ai.category == ApplicationInfo.CATEGORY_AUDIO) scene = "streaming";
            else if (browsers.contains(p)) scene = "browser";
            if (scene != null) out.get(scene).add(p);
        }
        return out;
    }

    private static void send(String prefix, List<String> pkgs) {
        for (int i = 0; i < pkgs.size(); i += 40) {
            List<String> chunk = pkgs.subList(i, Math.min(pkgs.size(), i + 40));
            StrandClient.call(prefix + String.join(" ", chunk));
        }
    }

    static void sync(Context c) {
        new Thread(() -> {
            List<String> games = installed(c);
            if (StrandClient.call("games clear") == null) return;
            send("games add ", games);
            StrandClient.call("scenes clear");
            for (Map.Entry<String, List<String>> e : scenes(c).entrySet()) {
                send("scenes add " + e.getKey() + " ", e.getValue());
            }
        }).start();
    }
}
