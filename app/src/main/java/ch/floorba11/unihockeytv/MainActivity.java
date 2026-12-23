package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Startbildschirm: Spiele mit Video, Webseiten-Kacheln, WLAN und Kiosk-Ausstieg. */
public class MainActivity extends Activity {
    /** Kacheln koennen auf GitHub geaendert werden, ohne die App neu zu installieren. */
    private static final String CONFIG =
            "https://raw.githubusercontent.com/floorba11/FloorballTV/main/kacheln.json";
    private static final String DEFAULT = "[{\"titel\":\"Swiss Unihockey\","
            + "\"url\":\"https://myapp.swissunihockey.ch/home\"},"
            + "{\"titel\":\"IFF Floorball\",\"url\":\"https://app.floorball.sport\"}]";

    private static final long GAMES_INTERVAL_MS = 2 * 60 * 1000;

    private LinearLayout games;
    private TextView gamesHint;
    private String shownGames;
    private long gamesLoaded = -GAMES_INTERVAL_MS;
    private GameFeed feed;
    private LinearLayout tiles;
    private String shown;
    private volatile boolean visible;
    private DevicePolicyManager dpm;
    private ComponentName admin;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        dpm = getSystemService(DevicePolicyManager.class);
        admin = new ComponentName(this, AdminReceiver.class);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(18), 0, dp(10));
        root.setBackgroundColor(Color.rgb(8, 22, 38));

        root.addView(heading("Swiss Unihockey: Livespiele und Wiederholungen", 20));
        gamesHint = heading("Spiele werden geladen …", 15);
        gamesHint.setTextColor(Color.rgb(160, 180, 200));
        root.addView(gamesHint);
        games = row();
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, 0, dp(28), 0);
        scroll.addView(games);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        root.addView(heading("Webseiten", 15));
        LinearLayout bottom = row();
        tiles = row();
        String saved = getPreferences(MODE_PRIVATE).getString("kacheln", DEFAULT);
        if (!showTiles(saved)) showTiles(DEFAULT);
        bottom.addView(tiles);
        bottom.addView(tile("WLAN", 16, 110, 56, v -> openWifi()));
        if (isKiosk()) bottom.addView(tile("Kiosk beenden", 16, 150, 56, v -> askExit()));
        root.addView(bottom);

        FrameLayout holder = new FrameLayout(this);
        holder.addView(root);
        setContentView(holder);
        tiles.getChildAt(0).requestFocus();

        feed = new GameFeed(this, holder, this::gamesReceived);
        showGames(getPreferences(MODE_PRIVATE).getString("spiele", "[]"));
    }

    /** null: Seite nicht erreichbar oder umgebaut; dann bleiben die letzten Spiele stehen. */
    private void gamesReceived(JSONArray list) {
        if (list == null) {
            if (games.getChildCount() == 0) {
                gamesHint.setText("Spiele konnten nicht geladen werden. Unten kannst du die Webseite öffnen.");
            }
            return;
        }
        gamesLoaded = SystemClock.elapsedRealtime();
        String json = list.toString();
        getPreferences(MODE_PRIVATE).edit().putString("spiele", json).apply();
        showGames(json);
        if (games.getChildCount() == 0) gamesHint.setText("Im Moment gibt es keine Spiele mit Video.");
    }

    private void showGames(String json) {
        if (json.equals(shownGames)) return;
        List<JSONObject> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) list.add(a.getJSONObject(i));
        } catch (JSONException e) {
            return;
        }
        shownGames = json;
        // Live zuerst, dann kommende (naechstes zuerst), dann Wiederholungen (neuste zuerst).
        long now = System.currentTimeMillis();
        list.sort((a, b) -> {
            int ga = group(a, now), gb = group(b, now);
            if (ga != gb) return ga - gb;
            int byTime = Long.compare(a.optLong("zeit"), b.optLong("zeit"));
            return ga == 2 ? -byTime : byTime;
        });
        View focused = games.getFocusedChild();
        int index = focused == null ? -1 : games.indexOfChild(focused);
        boolean first = games.getChildCount() == 0 && tiles.getChildAt(0).isFocused();
        games.removeAllViews();
        for (JSONObject g : list) {
            GameCard card = new GameCard(this, g);
            card.setOnClickListener(v -> startActivity(new Intent(this, WebActivity.class)
                    .putExtra("url", GameFeed.SITE + "/game-view/" + g.optInt("id"))
                    .putExtra("video", true)));
            games.addView(card);
        }
        gamesHint.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        if (list.isEmpty()) {
            if (index >= 0) tiles.getChildAt(0).requestFocus();
        } else if (index >= 0 || first) {
            games.getChildAt(Math.min(Math.max(index, 0), list.size() - 1)).requestFocus();
        }
    }

    private static int group(JSONObject g, long now) {
        if (g.optBoolean("live")) return 0;
        return g.optInt("status") != GameCard.ENDED && g.optLong("zeit") > now ? 1 : 2;
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        if (SystemClock.elapsedRealtime() - gamesLoaded >= GAMES_INTERVAL_MS) feed.load();
        new Thread(() -> {
            loadTiles();
            Updater.run(getApplicationContext(), () -> visible);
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
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (!isKiosk()) super.onBackPressed();
    }

    /** Holt die aktuelle Liste; ohne Internet bleibt die letzte gueltige stehen. */
    private void loadTiles() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(CONFIG).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            String json;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                json = new String(out.toByteArray(), StandardCharsets.UTF_8);
            } finally {
                c.disconnect();
            }
            runOnUiThread(() -> {
                if (isDestroyed() || json.equals(shown) || !showTiles(json)) return;
                if (getCurrentFocus() == null) tiles.getChildAt(0).requestFocus();
                getPreferences(MODE_PRIVATE).edit().putString("kacheln", json).apply();
            });
        } catch (IOException e) {
            Log.w("UnihockeyTV", "Kacheln nicht geladen", e);
        }
    }

    /** Zeigt die Liste nur an, wenn sie vollstaendig gueltig ist. */
    private boolean showTiles(String json) {
        List<View> views = new ArrayList<>();
        try {
            JSONArray list = new JSONArray(json);
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.getJSONObject(i);
                String url = o.getString("url");
                if (!url.startsWith("https://")) return false;
                views.add(tile(o.getString("titel"), 16, 190, 56, v -> open(url)));
            }
        } catch (JSONException e) {
            return false;
        }
        if (views.isEmpty()) return false;
        tiles.removeAllViews();
        for (View v : views) tiles.addView(v);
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

    private TextView heading(String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(8), dp(4), 0, dp(2));
        return t;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setClipToPadding(false);
        l.setClipChildren(false);
        return l;
    }

    private View tile(String text, int sp, int w, int h, View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setFocusable(true);
        t.setClickable(true);
        t.setOnClickListener(click);
        style(t, false);
        t.setOnFocusChangeListener((v, f) -> style(t, f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(w), dp(h));
        p.setMargins(dp(8), dp(6), dp(8), dp(6));
        t.setLayoutParams(p);
        return t;
    }

    private void style(View v, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(focused ? Color.rgb(36, 74, 114) : Color.rgb(20, 44, 72));
        g.setStroke(dp(3), focused ? Color.WHITE : Color.TRANSPARENT);
        v.setBackground(g);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
