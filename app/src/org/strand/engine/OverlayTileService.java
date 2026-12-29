// SPDX-License-Identifier: Apache-2.0
package org.strand.engine;

import android.content.ComponentName;
import android.content.Context;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick settings tile: the performance overlay for now, whatever the overlay setting says. */
public class OverlayTileService extends TileService {
    static void requestUpdate(Context c) {
        TileService.requestListeningState(c, new ComponentName(c, OverlayTileService.class));
    }

    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        GameMonitor m = GameMonitor.get(this);
        m.setTileOverlay(!m.tileOverlay());
        refresh();
    }

    private void refresh() {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(GameMonitor.get(this).tileOverlay() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.updateTile();
    }
}
