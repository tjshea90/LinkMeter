package standin;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.quicksettings.TileService;
import android.util.Log;

public class Tile extends TileService {
    static void show(Context c) {
        TileService.requestListeningState(c, new ComponentName(c, Tile.class));
    }

    @Override
    public void onStartListening() {
        android.service.quicksettings.Tile t = getQsTile();
        if (t != null) {
            t.setState(Vpn.up != null ? android.service.quicksettings.Tile.STATE_ACTIVE : android.service.quicksettings.Tile.STATE_INACTIVE);
            t.updateTile();
        }
        Log.i("standin", getPackageName() + " tile listens");
    }

    @Override
    public void onStopListening() {
        Log.i("standin", getPackageName() + " tile no longer listens");
    }

    @Override
    public void onClick() {
        Log.i("standin", getPackageName() + " tile clicked, locked: " + isLocked());
        if (getPackageName().endsWith("secure") && isLocked()) {
            unlockAndRun(this::go);
        } else {
            go();
        }
    }

    private void go() {
        startForegroundService(new Intent(this, Vpn.class).setAction(Vpn.up == null ? "on" : "off"));
    }
}
