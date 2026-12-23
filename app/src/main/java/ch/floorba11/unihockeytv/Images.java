package ch.floorba11.unihockeytv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Laedt Logos und Vorschaubilder im Hintergrund und verkleinert sie. */
final class Images {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(24 << 20) {
        @Override
        protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    private Images() { }

    static void into(ImageView view, String url, int widthPx) {
        if (!url.startsWith("https://")) return;
        Bitmap hit = CACHE.get(url);
        if (hit != null) { view.setImageBitmap(hit); return; }
        POOL.execute(() -> {
            try {
                Bitmap b = download(url, widthPx);
                if (b == null) return;
                CACHE.put(url, b);
                UI.post(() -> view.setImageBitmap(b));
            } catch (IOException e) {
                // ohne Bild bleibt die Karte benutzbar
            }
        });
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
