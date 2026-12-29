// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick settings tile: touch game mode in games, or off. */
public class GameTouchTileService extends TileService {
    @Override
    public void onStartListening() {
        new Thread(() -> {
            StrandClient.Reply r = StrandClient.call("status");
            String mode = r != null && r.ok ? r.map().get("touch_mode") : null;
            boolean supported = r != null && r.ok && "1".equals(r.map().get("touch_supported"));
            getMainExecutor().execute(() -> show(supported ? mode : null));
        }).start();
    }

    @Override
    public void onClick() {
        Tile t = getQsTile();
        if (t == null || t.getState() == Tile.STATE_UNAVAILABLE) return;
        String next = t.getState() == Tile.STATE_ACTIVE ? "off" : "games";
        StrandClient.async("touch " + next, r -> show(r != null && r.ok ? next : null));
    }

    private void show(String mode) {
        Tile t = getQsTile();
        if (t == null) return;
        if (mode == null) t.setState(Tile.STATE_UNAVAILABLE);
        else t.setState("off".equals(mode) ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        t.updateTile();
    }
}
