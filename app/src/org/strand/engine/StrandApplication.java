// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.app.Application;
import android.app.job.JobScheduler;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.view.Display;

/**
 * The persistent process: game and app kinds, thermal state and display
 * rotation for strandd, the performance overlay and game sessions.
 */
public class StrandApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Games.start(this);
        // Older versions scheduled their own storage and dexopt jobs; Android
        // runs those itself, so drop any that are still pending
        getSystemService(JobScheduler.class).cancelAll();
        // A hot device throttles; strandd uses a lighter blur while it is
        PowerManager pm = getSystemService(PowerManager.class);
        pm.addThermalStatusListener(getMainExecutor(),
                status -> StrandClient.async("thermal " + status, null));
        StrandClient.async("thermal " + pm.getCurrentThermalStatus(), null);
        // The touch controller's edge filter needs to know which edges are which
        DisplayManager dm = getSystemService(DisplayManager.class);
        dm.registerDisplayListener(new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int id) {}

            @Override
            public void onDisplayRemoved(int id) {}

            @Override
            public void onDisplayChanged(int id) {
                if (id == Display.DEFAULT_DISPLAY) sendRotation(dm);
            }
        }, null);
        sendRotation(dm);
        GameMonitor.get(this).start();
    }

    private int mRotation = -1;

    private void sendRotation(DisplayManager dm) {
        Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null || d.getRotation() == mRotation) return;
        mRotation = d.getRotation();
        StrandClient.async("rotation " + mRotation, null);
    }
}
