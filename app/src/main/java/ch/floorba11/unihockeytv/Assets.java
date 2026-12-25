package ch.floorba11.unihockeytv;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Liest Textdateien aus der App oder aus dem Internet. */
final class Assets {
    private Assets() { }

    static String read(Context c, String name) {
        try (InputStream in = c.getAssets().open(name)) {
            return text(in);
        } catch (IOException e) {
            throw new IllegalStateException(e); // Datei gehoert zur App
        }
    }

    /** Nicht auf dem UI-Thread aufrufen. */
    static String download(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setUseCaches(false); // nur Bilder kommen aus dem Speicher (siehe Images.keepOnDisk)
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        try (InputStream in = c.getInputStream()) {
            return text(in);
        } finally {
            c.disconnect();
        }
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
