package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ViewGroup;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.function.Consumer;

/** Laedt die Spiele mit Video ueber eine verdeckte Webseite, mit der Anmeldung der App. */
final class GameFeed {
    static final String SITE = "https://myapp.swissunihockey.ch";
    private static final String URL = SITE + "/league-organizer/1";
    private static final long POLL_MS = 1500;
    private static final int MAX_POLLS = 40;

    private final Activity activity;
    private final FrameLayout holder;
    private final Consumer<JSONArray> result;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final String script;
    private WebView web;
    private JSONArray best;
    private int polls, unchanged, total;

    /** result bekommt null, wenn die Seite keine Spiele geliefert hat. */
    GameFeed(Activity activity, FrameLayout holder, Consumer<JSONArray> result) {
        this.activity = activity;
        this.holder = holder;
        this.result = result;
        script = Assets.read(activity, "spiele.js");
    }

    void load() {
        if (web != null) return;
        best = null;
        polls = unchanged = total = 0;
        web = new WebView(activity);
        web.setFocusable(false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !"https".equals(r.getUrl().getScheme());
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                // Kurz nach dem Einschalten ist das WLAN oft noch nicht verbunden.
                if (r.isForMainFrame()) handler.postDelayed(() -> { if (web == v) v.loadUrl(URL); }, 4000);
            }
        });
        // Hinter dem Startbildschirm, darum nie sichtbar.
        holder.addView(web, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.loadUrl(URL);
        handler.postDelayed(this::poll, POLL_MS);
    }

    void stop() {
        handler.removeCallbacksAndMessages(null);
        if (web == null) return;
        holder.removeView(web);
        web.destroy();
        web = null;
    }

    private void poll() {
        web.evaluateJavascript(script, value -> {
            if (web == null) return;
            read(value);
            if (unchanged >= 3 || ++polls >= MAX_POLLS) {
                stop();
                result.accept(best);
            } else {
                handler.postDelayed(this::poll, POLL_MS);
            }
        });
    }

    private void read(String value) {
        try {
            Object text = new JSONTokener(value).nextValue();
            if (!(text instanceof String)) return;
            JSONObject o = new JSONObject((String) text);
            if (o.optInt("alle") == 0) return;
            // Vorschaubilder kommen oft spaeter als die Spiele; auf beides warten.
            int all = o.optInt("alle") * 100 + o.optInt("bilder");
            unchanged = all == total ? unchanged + 1 : 0;
            total = all;
            best = o.getJSONArray("spiele");
        } catch (JSONException e) {
            Log.w("UnihockeyTV", "Spiele nicht lesbar", e);
        }
    }
}
