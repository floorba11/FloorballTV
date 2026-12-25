package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Startbildschirm: Mediathek, Webseiten, WLAN und Kiosk-Ausstieg. */
public class MainActivity extends Activity implements Feed.Listener {
    /** Kacheln koennen auf GitHub geaendert werden, ohne die App neu zu installieren. */
    private static final String REPO = "https://raw.githubusercontent.com/floorba11/FloorballTV/main/";
    private static final String DEFAULT = "[{\"titel\":\"Swiss Unihockey\","
            + "\"url\":\"https://myapp.swissunihockey.ch/home\"},"
            + "{\"titel\":\"IFF Floorball\",\"url\":\"https://app.floorball.sport\"}]";

    private static final long FEED_INTERVAL_MS = 5 * 60 * 1000, SCHEDULE_INTERVAL_MS = 3 * 60 * 60 * 1000;
    private static final int FIRST_LOAD = 24, REFRESH = 8;

    private Library library;
    private volatile List<Tournament> tournaments;
    private volatile Bundesliga bundesliga;
    private volatile long scheduleLoaded = -SCHEDULE_INTERVAL_MS;
    private HomeScreen home;
    private Feed feed;
    private LiveScores scores;
    private long feedLoaded = -FEED_INTERVAL_MS;
    private String shown;
    private volatile boolean visible;
    private DevicePolicyManager dpm;
    private ComponentName admin;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        dpm = getSystemService(DevicePolicyManager.class);
        admin = new ComponentName(this, AdminReceiver.class);
        Images.keepOnDisk(this);
        library = Library.get(this);
        if (!setTournaments(getPreferences(MODE_PRIVATE).getString("turniere", ""))) setTournaments(Assets.read(this, "turniere.json"));
        Remote.start(this);
        home = new HomeScreen(this, library, this::showPhone, i -> startActivity(new Intent(this, VideoActivity.class).putExtras(i.clip())));
        bundesliga = Bundesliga.stored(this);
        FrameLayout holder = new FrameLayout(this);
        holder.addView(home);
        setContentView(holder);
        feed = new Feed(this, holder, this);
        scores = new LiveScores(this, holder, library, () -> home.refresh());
        scores.setBundesliga(bundesliga);
        if (!showTiles(getPreferences(MODE_PRIVATE).getString("kacheln", DEFAULT))) showTiles(DEFAULT);
    }

    @Override
    public void loaded(String kind, String league, List<Item> items) {
        library.update(kind, league, items);
        home.refresh();
    }

    @Override
    public void finished(boolean anything) {
        scores.start(null);
        if (anything) feedLoaded = SystemClock.elapsedRealtime();
        home.setStatus("Videos konnten nicht geladen werden. Unter «Mehr» kannst du die Webseite öffnen.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        boolean reload = SystemClock.elapsedRealtime() - feedLoaded >= FEED_INTERVAL_MS;
        int amount = library.isEmpty() ? FIRST_LOAD : REFRESH;
        scores.start(reload ? () -> feed.load(amount, tournaments) : null); // laufende Spiele zuerst
        new Thread(() -> {
            loadTiles();
            loadTournaments();
            Updater.run(getApplicationContext(), () -> visible);
            // Kurz nach dem Einschalten ist das WLAN oft noch nicht verbunden.
            for (int i = 0; i < 4 && visible && !loadBundesliga(); i++) SystemClock.sleep(6000);
        }).start();
        if (!isKiosk()) return;
        String wifi = wifiPackage();
        dpm.setLockTaskPackages(admin, wifi == null
                ? new String[]{getPackageName()} : new String[]{getPackageName(), wifi});
        dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_HOME
                | DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS);
        IntentFilter home = new IntentFilter(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.addCategory(Intent.CATEGORY_DEFAULT);
        dpm.addPersistentPreferredActivity(admin, home, new ComponentName(this, MainActivity.class));
        try {
            startLockTask();
        } catch (IllegalArgumentException | IllegalStateException e) {
            Toast.makeText(this, "Kiosk-Sperre nicht aktiv: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onPause() {
        visible = false;
        feed.stop();
        scores.stop();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (!home.back() && !isKiosk()) super.onBackPressed();
    }

    /** Holt die aktuelle Liste; ohne Internet bleibt die letzte gueltige stehen. */
    private void loadTiles() {
        try {
            String json = Assets.download(REPO + "kacheln.json");
            runOnUiThread(() -> {
                if (isDestroyed() || json.equals(shown) || !showTiles(json)) return;
                getPreferences(MODE_PRIVATE).edit().putString("kacheln", json).apply();
            });
        } catch (IOException e) {
            Log.w("UnihockeyTV", "Kacheln nicht geladen", e);
        }
    }

    /** Die Turniere der IFF; neue lassen sich auf GitHub eintragen, ohne die App zu aendern. */
    private void loadTournaments() {
        try {
            String json = Assets.download(REPO + "app/src/main/assets/turniere.json");
            if (setTournaments(json)) getPreferences(MODE_PRIVATE).edit().putString("turniere", json).apply();
        } catch (IOException e) {
            Log.w("UnihockeyTV", "Turniere nicht geladen", e);
        }
    }

    private boolean setTournaments(String json) {
        try {
            tournaments = Tournament.parse(json);
            return true;
        } catch (JSONException e) {
            return false; // die bisherige Liste gilt weiter
        }
    }

    /** Ligen und Logos von GitHub, danach der Spielplan aus dem Saisonmanager. */
    private boolean loadBundesliga() {
        if (SystemClock.elapsedRealtime() - scheduleLoaded < SCHEDULE_INTERVAL_MS) return true;
        try {
            String json = Assets.download(REPO + "app/src/main/assets/bundesliga.json");
            bundesliga = new Bundesliga(json);
            getPreferences(MODE_PRIVATE).edit().putString("bundesliga", json).apply();
        } catch (IOException | JSONException e) {
            Log.w("UnihockeyTV", "Ligen der Bundesliga nicht geladen", e); // die gespeicherten gelten weiter
        }
        try {
            List<Item> games = bundesliga.schedule();
            scheduleLoaded = SystemClock.elapsedRealtime();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                scores.setBundesliga(bundesliga);
                library.germanSchedule(games);
                home.refresh();
            });
            return true;
        } catch (IOException e) {
            Log.w("UnihockeyTV", "Spielplan der Bundesliga nicht geladen", e);
            return false;
        }
    }


    /** Uebernimmt die Liste nur, wenn sie vollstaendig gueltig ist. */
    private boolean showTiles(String json) {
        Map<String, Runnable> tiles = new LinkedHashMap<>();
        try {
            JSONArray list = new JSONArray(json);
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.getJSONObject(i);
                String url = o.getString("url");
                if (!url.startsWith("https://")) return false;
                tiles.put(o.getString("titel"), () -> open(url));
            }
        } catch (JSONException e) {
            return false;
        }
        if (tiles.isEmpty()) return false;
        tiles.put("Mit dem Handy bedienen", this::showPhone);
        tiles.put("WLAN", this::openWifi);
        if (isKiosk()) tiles.put("Kiosk beenden", this::askExit);
        home.setMoreTiles(tiles);
        shown = json;
        return true;
    }

    private boolean isKiosk() {
        return dpm.isDeviceOwnerApp(getPackageName());
    }

    private void open(String url) {
        startActivity(new Intent(this, WebActivity.class).putExtra("url", url));
    }

    private String wifiPackage() {
        ComponentName c = new Intent(Settings.ACTION_WIFI_SETTINGS).resolveActivity(getPackageManager());
        // Ohne Paketfreigabe kann die Abfrage leer sein; das ist das uebliche Paket auf Android TV.
        return c == null ? "com.android.tv.settings" : c.getPackageName();
    }

    private void openWifi() {
        try {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        } catch (RuntimeException e) {
            Toast.makeText(this, "WLAN-Einstellungen nicht gefunden", Toast.LENGTH_LONG).show();
        }
    }

    /** QR-Code fuer die Bedienung vom Handy. */
    private void showPhone() {
        String address = Remote.address();
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Mit dem Handy bedienen").setPositiveButton("Schliessen", null);
        if (address == null) {
            dialog.setMessage("Der Fernseher ist nicht mit dem WLAN verbunden.").show();
            return;
        }
        Ui ui = new Ui(this);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(ui.dp(24), ui.dp(12), ui.dp(24), 0);
        box.setGravity(Gravity.CENTER_VERTICAL);
        ImageView code = new ImageView(this);
        code.setImageBitmap(Remote.qrCode(address, ui.dp(190)));
        box.addView(code, new LinearLayout.LayoutParams(ui.dp(190), ui.dp(190)));
        TextView text = ui.text("", 15, Color.WHITE, false);
        text.setSingleLine(false);
        text.setText("1. Handy mit dem gleichen WLAN verbinden\n\n2. Kamera öffnen und den Code scannen\n\n"
                + "3. Seite öffnen, Spiel wählen, fertig\n\n" + address);
        text.setPadding(ui.dp(24), 0, 0, 0);
        box.addView(text, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        dialog.setView(box).show().getWindow().setLayout(ui.dp(640), Ui.WRAP);
    }

    private void askExit() {
        new AlertDialog.Builder(this)
                .setTitle("Kiosk beenden?")
                .setMessage("Der Chromecast ist danach wieder normal benutzbar. "
                        + "Zum erneuten Sperren brauchst du wieder den PC.")
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Beenden", (d, w) -> exitKiosk())
                .show();
    }

    @SuppressWarnings("deprecation")
    private void exitKiosk() {
        stopLockTask();
        dpm.clearPackagePersistentPreferredActivities(admin, getPackageName());
        dpm.clearDeviceOwnerApp(getPackageName());
        finish();
    }
}
