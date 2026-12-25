package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Bedienung vom Handy: eine kleine Webseite im eigenen WLAN (handy.html).
 * Nur wer den QR-Code auf dem Fernseher gesehen hat, kennt den Code in der Adresse.
 */
final class Remote {
    private static final int PORT = 8099, MAX_LINE = 4000, MAX_HEADERS = 60;

    private static Remote running;

    private final Context context;
    private final String code, page;
    private final Library library;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private Activity screen; // gerade sichtbar; nur im UI-Thread

    /** Einmal pro App-Start; laeuft weiter, solange die App laeuft. */
    static void start(Activity a) {
        if (running == null) running = new Remote(a.getApplication());
    }

    private Remote(Application app) {
        context = app;
        library = Library.get(app);
        page = Assets.read(app, "handy.html");
        SharedPreferences prefs = app.getSharedPreferences("MainActivity", Context.MODE_PRIVATE);
        if (!prefs.contains("handyCode")) prefs.edit().putString("handyCode", randomCode()).apply();
        code = prefs.getString("handyCode", "");
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) { screen = a; }
            @Override public void onActivityPaused(Activity a) { if (screen == a) screen = null; }
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivityStopped(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityDestroyed(Activity a) { }
        });
        new Thread(this::listen, "Handy").start();
    }

    private static String randomCode() {
        String letters = "abcdefghjkmnpqrstuvwxyz23456789"; // ohne leicht verwechselbare Zeichen
        SecureRandom random = new SecureRandom();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 12; i++) s.append(letters.charAt(random.nextInt(letters.length())));
        return s.toString();
    }

    // ---- Adresse und QR-Code ----

    /** Adresse fuer das Handy; null ohne WLAN. */
    static String address() {
        if (running == null) return null;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || !n.getName().matches("(wlan|eth).*")) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (a instanceof Inet4Address) return "http://" + a.getHostAddress() + ":" + PORT + "/" + running.code;
                }
            }
        } catch (SocketException e) {
            Log.w("UnihockeyTV", "Keine Netzwerkadresse", e);
        }
        return null;
    }

    static Bitmap qrCode(String text, int size) {
        try {
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
            Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) b.setPixel(x, y, m.get(x, y) ? Color.BLACK : Color.WHITE);
            return b;
        } catch (WriterException e) {
            throw new IllegalStateException(e); // die Adresse ist immer kurz genug
        }
    }

    // ---- Webserver ----

    private void listen() {
        try (ServerSocket server = new ServerSocket(PORT)) {
            while (true) {
                Socket s = server.accept();
                pool.execute(() -> answer(s));
            }
        } catch (IOException e) {
            Log.w("UnihockeyTV", "Handy-Bedienung nicht verfuegbar", e);
        }
    }

    private void answer(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(5000);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String[] request = line(in).split(" ");
            for (int i = 0; i < MAX_HEADERS && !line(in).isEmpty(); i++) { /* Kopfzeilen brauchen wir nicht */ }
            Uri uri = Uri.parse(request.length > 1 ? request[1] : "");
            List<String> path = uri.getPathSegments();
            if (path.isEmpty() || !path.get(0).equals(code)) {
                send(s, "404 Not Found", "text/plain", "Bitte den QR-Code auf dem Fernseher scannen.");
            } else if (request[0].equals("GET") && path.size() == 1) {
                send(s, "200 OK", "text/html", page);
            } else if (request[0].equals("GET") && path.get(1).equals("spiele")) {
                send(s, "200 OK", "application/json", onUi(this::games));
            } else if (request[0].equals("GET") && path.get(1).equals("jetzt")) {
                send(s, "200 OK", "application/json", onUi(this::now));
            } else if (request[0].equals("POST")) { // nur POST loest etwas aus
                String key = uri.getQueryParameter("spiel");
                send(s, "200 OK", "application/json", onUi(() -> command(path.get(1), key == null ? "" : key)));
            } else {
                send(s, "404 Not Found", "text/plain", "");
            }
        } catch (IOException | RuntimeException e) {
            Log.w("UnihockeyTV", "Anfrage vom Handy: " + e);
        }
    }

    private static String line(BufferedReader in) throws IOException {
        StringBuilder s = new StringBuilder();
        for (int c; (c = in.read()) >= 0 && c != '\n'; ) {
            if (s.length() > MAX_LINE) throw new IOException("Zeile zu lang");
            if (c != '\r') s.append((char) c);
        }
        return s.toString();
    }

    private static void send(Socket s, String status, String type, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + "\r\nContent-Type: " + type + "; charset=utf-8\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n";
        OutputStream out = s.getOutputStream();
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private interface Answer { Object get() throws JSONException; }

    /** Sammlung und Bildschirm gehoeren dem UI-Thread. */
    private String onUi(Answer work) throws IOException {
        FutureTask<String> task = new FutureTask<>(() -> work.get().toString());
        ui.post(task);
        try {
            return task.get(5, TimeUnit.SECONDS);
        } catch (InterruptedException | ExecutionException | TimeoutException e) {
            throw new IOException(e);
        }
    }

    // ---- Antworten, alle im UI-Thread ----

    private JSONArray games() throws JSONException {
        JSONArray all = new JSONArray();
        for (Item i : library.streams(i -> true)) all.put(describe(i));
        for (Item i : library.videos(Item.HIGHLIGHT, i -> true)) all.put(describe(i));
        for (Item i : library.videos(Item.REPLAY, i -> true)) all.put(describe(i));
        return all;
    }

    private JSONObject describe(Item i) throws JSONException {
        return new JSONObject().put("id", i.key()).put("art", i.isLive() ? Item.LIVE : i.kind)
                .put("heim", i.home).put("gast", i.away).put("heimLogo", i.homeLogo).put("gastLogo", i.awayLogo)
                .put("liga", i.league).put("wann", i.date()).put("stand", i.score()).put("marke", i.badge())
                .put("pass", i.passBadge()).put("passFehlt", i.mayNeedPass() && i.pass().equals(Item.NEEDED))
                .put("pause", i.isBreak()).put("wichtig", i.isTop() || i.iff || i.german)
                .put("favorit", library.isFavorite(i)).put("offen", i.hasStream() && !i.isUpcoming());
    }

    private JSONObject now() throws JSONException {
        JSONObject o = new JSONObject().put("da", screen != null).put("video", screen instanceof VideoActivity || screen instanceof WebActivity);
        if (screen instanceof VideoActivity) ((VideoActivity) screen).describe(o);
        return o;
    }

    private JSONObject command(String what, String key) throws JSONException {
        JSONObject answer = new JSONObject();
        if (screen == null) return answer.put("fehler", "Öffne zuerst Unihockey TV auf dem Fernseher.");
        VideoActivity video = screen instanceof VideoActivity ? (VideoActivity) screen : null;
        if (what.equals("zeigen") || what.equals("daneben")) {
            Item i = library.find(key);
            if (i == null || !i.hasStream() || i.isUpcoming()) return answer.put("fehler", "Dieses Video gibt es nicht mehr.");
            if (i.mayNeedPass()) library.forgetPass(i); // vielleicht wurde der Pass eben gekauft
            if (video != null) {
                video.fromPhone(i, what.equals("daneben"));
            } else {
                Activity old = screen;
                old.startActivity(new Intent(old, VideoActivity.class).putExtras(i.clip()));
                if (old instanceof WebActivity) old.finish();
            }
            return answer;
        }
        if (what.equals("schliessen") && !(screen instanceof MainActivity)) screen.finish();
        else if (video != null) video.fromPhone(what);
        return answer;
    }
}
