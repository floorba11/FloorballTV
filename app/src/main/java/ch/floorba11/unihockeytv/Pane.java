package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Ein Video auf dem Bildschirm: allein im Vollbild oder zu zweit nebeneinander. */
abstract class Pane extends FrameLayout {
    interface Host {
        /** Das erste Bild ist da. */
        void started(Pane p);

        void ended(Pane p);

        /** Laesst sich hier nicht abspielen; page zeigt es stattdessen, message erklaert es. */
        void failed(Pane p, Intent page, String message);

        void message(Pane p, String text);
    }

    static final long UNKNOWN = -1;

    final Bundle clip;
    final Activity activity;
    final Host host;
    private final ImageView still;
    private final ProgressBar spinner;
    private final TextView note;
    private boolean closed;

    static Pane create(Activity a, Bundle clip, Host host) {
        return clip.getBoolean("youtube") ? new YoutubePane(a, clip, host) : new StreamPane(a, clip, host);
    }

    Pane(Activity a, Bundle clip, Host host) {
        super(a);
        activity = a;
        this.clip = clip;
        this.host = host;
        Ui ui = new Ui(a);
        setBackgroundColor(Color.BLACK);
        still = new ImageView(a); // Vorschaubild, bis das Video laeuft
        still.setScaleType(ImageView.ScaleType.CENTER_CROP);
        still.setBackgroundColor(Color.BLACK);
        still.setColorFilter(Color.argb(150, 0, 0, 0));
        Images.into(still, text("image"), ui.dp(640));
        addView(still, new LayoutParams(Ui.FILL, Ui.FILL));
        spinner = new ProgressBar(a);
        addView(spinner, new LayoutParams(ui.dp(56), ui.dp(56), Gravity.CENTER));
        note = ui.text("", 15, Color.WHITE, false);
        note.setSingleLine(false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(ui.dp(30), 0, ui.dp(30), 0);
        addView(note, new LayoutParams(Ui.FILL, Ui.WRAP, Gravity.CENTER));
    }

    final String text(String name) { return clip.getString(name, ""); }

    abstract void start();

    abstract void setSound(boolean on);

    /** Zu zweit genuegt ein kleineres Bild; das schont den Chromecast. */
    void setSmall(boolean small) { }

    abstract boolean isPlaying();

    abstract void setPlaying(boolean on);

    /** false, wenn sich das Video nicht spulen laesst. */
    abstract boolean seek(int seconds);

    abstract boolean isLive();

    abstract boolean isReady();

    /** In Millisekunden oder UNKNOWN. */
    abstract long position();

    abstract long duration();

    /** Technische Angaben fuer die Fehlersuche per Foto. */
    abstract String details();

    void release() {
        closed = true;
    }

    final boolean isClosed() { return closed || activity.isFinishing(); }

    final void showVideo() {
        still.setVisibility(View.GONE);
        spinner.setVisibility(View.GONE);
        Log.i("UnihockeyTV", "Erstes Bild: " + details());
        host.started(this);
    }

    final void showSpinner(boolean on) { spinner.setVisibility(on ? View.VISIBLE : View.GONE); }

    /** Bleibt stehen, wenn das Video neben einem anderen nicht laeuft. */
    final void showNote(String s) {
        showSpinner(false);
        note.setText(s);
    }

    /** Verdeckte Webseite hinter dem Vorschaubild. */
    final WebView openWeb(WebViewClient client) {
        WebView web = new WebView(activity);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setFocusable(false);
        web.setBackgroundColor(Color.BLACK);
        web.setWebViewClient(client);
        addView(web, 0, new LayoutParams(Ui.FILL, Ui.FILL));
        return web;
    }

    /** Bleibt auf Webadressen und beendet das Video, wenn der Speicher ausgeht. */
    class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            String scheme = r.getUrl().getScheme();
            return !"https".equals(scheme) && !"http".equals(scheme);
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            if (!isClosed()) host.ended(Pane.this);
            return true;
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame()) Log.w("UnihockeyTV", "Seite: " + e.getDescription());
        }
    }

    static JSONObject parse(String value) {
        try {
            Object text = new JSONTokener(value).nextValue();
            if (text instanceof String && !((String) text).isEmpty()) return new JSONObject((String) text);
        } catch (JSONException e) {
            Log.w("UnihockeyTV", "Antwort der Seite nicht lesbar", e);
        }
        return new JSONObject();
    }
}
