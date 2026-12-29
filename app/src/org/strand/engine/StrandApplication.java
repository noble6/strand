// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.app.Application;
import android.app.job.JobScheduler;
import android.os.PowerManager;

/** The persistent process: game detection and thermal state for strandd. */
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
    }
}
