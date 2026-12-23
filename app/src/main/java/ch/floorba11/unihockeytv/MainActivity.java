package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Startbildschirm: zwei Kacheln, WLAN und Kiosk-Ausstieg. */
public class MainActivity extends Activity {
    private DevicePolicyManager dpm;
    private ComponentName admin;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        dpm = getSystemService(DevicePolicyManager.class);
        admin = new ComponentName(this, AdminReceiver.class);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.rgb(8, 22, 38));

        LinearLayout tiles = row();
        View first = tile("Swiss Unihockey", 28, 340, 190, v -> open("https://myapp.swissunihockey.ch/home"));
        tiles.addView(first);
        tiles.addView(tile("IFF Floorball", 28, 340, 190, v -> open("https://app.floorball.sport")));
        root.addView(tiles);

        LinearLayout tools = row();
        tools.addView(tile("WLAN", 16, 160, 56, v -> openWifi()));
        if (isKiosk()) tools.addView(tile("Kiosk beenden", 16, 160, 56, v -> askExit()));
        root.addView(tools);

        setContentView(root);
        first.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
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
    public void onBackPressed() {
        if (!isKiosk()) super.onBackPressed();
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

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, dp(12), 0, dp(12));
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
        p.setMargins(dp(14), 0, dp(14), 0);
        t.setLayoutParams(p);
        return t;
    }

    private void style(View v, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(focused ? Color.rgb(200, 30, 45) : Color.rgb(24, 56, 90));
        g.setStroke(dp(3), focused ? Color.WHITE : Color.TRANSPARENT);
        v.setBackground(g);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
