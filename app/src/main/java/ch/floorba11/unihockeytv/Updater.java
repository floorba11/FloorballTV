package ch.floorba11.unihockeytv;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.BooleanSupplier;

/** Installiert die neuste Version aus den GitHub-Releases. Android prueft dabei die Signatur. */
final class Updater {
    private static final String BASE =
            "https://github.com/floorba11/FloorballTV/releases/latest/download/";
    private static final long INTERVAL_MS = 30 * 60 * 1000;
    private static long lastCheck = -INTERVAL_MS;

    private Updater() { }

    /** Nicht im UI-Thread aufrufen. Installiert nur, solange der Startbildschirm sichtbar ist. */
    static synchronized void run(Context c, BooleanSupplier onHomeScreen) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastCheck < INTERVAL_MS) return;
        lastCheck = now;
        try {
            long installed = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode();
            long latest;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(open("version.txt")))) {
                latest = Long.parseLong(String.valueOf(r.readLine()).trim());
            }
            if (latest > installed) install(c, onHomeScreen);
        } catch (IOException | NumberFormatException | PackageManager.NameNotFoundException
                 | SecurityException e) {
            Log.w("UnihockeyTV", "Update nicht moeglich", e);
        }
    }

    private static void install(Context c, BooleanSupplier onHomeScreen) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = installer.createSession(p);
        boolean committed = false;
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (InputStream in = open("UnihockeyTV.apk"); OutputStream out = s.openWrite("app", 0, -1)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            if (onHomeScreen.getAsBoolean()) {
                int flags = PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                s.commit(PendingIntent.getBroadcast(c, id,
                        new Intent(c, UpdateReceiver.class), flags).getIntentSender());
                committed = true;
            } else {
                lastCheck = -INTERVAL_MS; // beim naechsten Startbildschirm nochmals
            }
        } finally {
            if (!committed) installer.abandonSession(id);
        }
    }

    private static InputStream open(String file) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + file).openConnection();
        h.setUseCaches(false);
        h.setConnectTimeout(8000);
        h.setReadTimeout(20000);
        return h.getInputStream();
    }
}
