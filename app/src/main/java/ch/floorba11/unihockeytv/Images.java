package ch.floorba11.unihockeytv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.http.HttpResponseCache;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Laedt Logos und Vorschaubilder im Hintergrund, verkleinert sie und bestimmt die Teamfarbe. */
final class Images {
    static final int NEUTRAL = Color.rgb(44, 52, 68);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final Map<String, Integer> COLORS = new ConcurrentHashMap<>();
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(24 << 20) {
        @Override
        protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    private Images() { }

    /** Logos und Vorschaubilder auf dem Geraet behalten, damit sie nicht bei jedem Blaettern neu geladen werden. */
    static void keepOnDisk(Context c) {
        try {
            if (HttpResponseCache.getInstalled() == null) HttpResponseCache.install(new File(c.getCacheDir(), "bilder"), 60 << 20);
        } catch (IOException e) {
            Log.w("UnihockeyTV", "Bilder werden nicht gespeichert", e);
        }
    }

    static void into(ImageView view, String url, int widthPx) {
        view.setTag(url); // ein spaeter eintreffendes altes Bild darf das neue nicht ersetzen
        load(url, widthPx, b -> { if (url.equals(view.getTag())) view.setImageBitmap(b); });
    }

    /** Kraeftigste Farbe des Logos, abgedunkelt als Hintergrund. */
    static void color(String url, int widthPx, IntConsumer done) {
        Integer known = COLORS.get(url);
        if (known != null) { done.accept(known); return; }
        load(url, widthPx, b -> done.accept(COLORS.computeIfAbsent(url, u -> mainColor(b))));
    }

    private static void load(String url, int widthPx, Consumer<Bitmap> done) {
        if (!url.startsWith("https://")) return;
        Bitmap hit = CACHE.get(url);
        if (hit != null) { done.accept(hit); return; }
        POOL.execute(() -> {
            try {
                Bitmap b = CACHE.get(url) != null ? CACHE.get(url) : download(url, widthPx);
                if (b == null) return;
                CACHE.put(url, b);
                UI.post(() -> done.accept(b));
            } catch (IOException e) {
                // ohne Bild bleibt die Karte benutzbar
            }
        });
    }

    private static int mainColor(Bitmap b) {
        float[] hsv = new float[3], weight = new float[12], sin = new float[12], cos = new float[12], saturation = new float[12];
        int step = Math.max(1, b.getWidth() / 32);
        for (int y = 0; y < b.getHeight(); y += step) {
            for (int x = 0; x < b.getWidth(); x += step) {
                int c = b.getPixel(x, y);
                Color.colorToHSV(c, hsv);
                if (Color.alpha(c) < 128 || hsv[1] < 0.35f || hsv[2] < 0.2f) continue; // Weiss, Grau und Schwarz zaehlen nicht
                int bin = Math.min(11, (int) (hsv[0] / 30));
                float w = hsv[1] * hsv[2];
                weight[bin] += w;
                sin[bin] += w * Math.sin(Math.toRadians(hsv[0]));
                cos[bin] += w * Math.cos(Math.toRadians(hsv[0]));
                saturation[bin] += w * hsv[1];
            }
        }
        int best = 0;
        for (int i = 1; i < 12; i++) if (weight[i] > weight[best]) best = i;
        if (weight[best] == 0) return NEUTRAL;
        float hue = (float) (Math.toDegrees(Math.atan2(sin[best], cos[best])) + 360) % 360;
        return Color.HSVToColor(new float[]{hue, Math.min(0.8f, saturation[best] / weight[best]), 0.42f});
    }

    private static Bitmap download(String url, int widthPx) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        } finally {
            c.disconnect();
        }
        byte[] data = out.toByteArray();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        o.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, o.outWidth / widthPx)));
        o.inJustDecodeBounds = false;
        if (url.endsWith(".jpg")) o.inPreferredConfig = Bitmap.Config.RGB_565; // halber Speicher, Fotos ohne Transparenz
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }
}
