package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ViewGroup;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.List;

/** Laedt die Mediathek von Swiss Unihockey ueber eine verdeckte Webseite, Seite um Seite. */
final class Feed {
    interface Listener {
        /** Neue Videos einer Art; bei LIVE und PLANNED ist die Liste vollstaendig. */
        void loaded(String kind, List<Item> items);

        void finished(boolean anything);
    }

    private static final String BASE = "https://myapp.swissunihockey.ch/league-organizer/1";
    private static final String[][] PAGES = {
            {"/highlights", Item.HIGHLIGHT}, {"/play", Item.LIVE}, {"", Item.LIVE},
            {"/planned", Item.PLANNED}, {"/replays", Item.REPLAY}};
    private static final long POLL_MS = 1200;
    private static final int MAX_POLLS = 40, SETTLED = 4;

    private final Activity activity;
    private final FrameLayout holder;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final String script;
    private final List<Item> live = new ArrayList<>();
    private WebView web;
    private int page, polls, unchanged, limit;
    private boolean anything;
    private List<Item> current = new ArrayList<>();

    Feed(Activity activity, FrameLayout holder, Listener listener) {
        this.activity = activity;
        this.holder = holder;
        this.listener = listener;
        script = Assets.read(activity, "medien.js");
    }

    /** limit: so viele Videos pro Seite genuegen. */
    void load(int limit) {
        if (web != null) return;
        this.limit = limit;
        anything = false;
        live.clear();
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
                if (r.isForMainFrame()) handler.postDelayed(() -> { if (web == v) v.reload(); }, 4000);
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                stop(); // zu wenig Speicher: die gespeicherten Videos bleiben sichtbar
                return true;
            }
        });
        // Hinter dem Startbildschirm, darum nie sichtbar.
        holder.addView(web, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        open(0);
    }

    void stop() {
        handler.removeCallbacksAndMessages(null);
        if (web == null) return;
        holder.removeView(web);
        web.destroy();
        web = null;
    }

    private void open(int index) {
        page = index;
        polls = unchanged = 0;
        current = new ArrayList<>();
        web.loadUrl(BASE + PAGES[page][0]);
        handler.postDelayed(this::poll, POLL_MS);
    }

    private void poll() {
        WebView asked = web;
        web.evaluateJavascript(script, value -> {
            if (web == null || web != asked) return;
            List<Item> found = read(value);
            // Livestreams fehlen meistens ganz; dort zaehlt auch eine leere Liste als fertig.
            boolean started = !found.isEmpty() || polls > 8 && isLivePage();
            if (current.isEmpty() && !found.isEmpty() && !isLivePage()) {
                listener.loaded(PAGES[page][1], found); // die ersten sofort zeigen
            }
            unchanged = started && found.size() == current.size() ? unchanged + 1 : 0;
            current = found;
            if (unchanged >= SETTLED || found.size() >= limit || ++polls >= MAX_POLLS) done();
            else handler.postDelayed(this::poll, POLL_MS);
        });
    }

    private boolean isLivePage() { return PAGES[page][1].equals(Item.LIVE); }

    private void done() {
        anything |= !current.isEmpty();
        if (isLivePage()) {
            for (Item i : current) if (i.kind.equals(Item.LIVE)) live.add(i);
            if (!PAGES[page + 1][1].equals(Item.LIVE)) listener.loaded(Item.LIVE, live);
        } else if (!current.isEmpty()) {
            listener.loaded(PAGES[page][1], current);
        }
        if (page + 1 < PAGES.length) {
            open(page + 1);
        } else {
            stop();
            listener.finished(anything);
        }
    }

    private List<Item> read(String value) {
        List<Item> list = new ArrayList<>();
        try {
            Object text = new JSONTokener(value).nextValue();
            if (!(text instanceof String)) return list;
            JSONArray a = new JSONArray((String) text);
            for (int i = 0; i < a.length(); i++) {
                // Auf den Startseiten zaehlen nur laufende Streams, darum dort keine Art.
                list.add(new Item(a.getJSONObject(i), isLivePage() ? "" : PAGES[page][1]));
            }
        } catch (JSONException e) {
            Log.w("UnihockeyTV", "Mediathek nicht lesbar", e);
        }
        return list;
    }
}
