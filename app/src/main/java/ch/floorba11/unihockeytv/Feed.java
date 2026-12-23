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
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.List;

/** Laedt die Mediatheken von Swiss Unihockey und IFF ueber eine verdeckte Webseite, Seite um Seite. */
final class Feed {
    interface Listener {
        /** Neue Videos einer Art; league nur, wenn die Liste von der Seite dieser Liga stammt. */
        void loaded(String kind, String league, List<Item> items);

        void finished(boolean anything);
    }

    private static final String ALL = "/league-organizer/1";
    /** Nummern der Ligaseiten in der Saison 2026/27, in der Reihenfolge von Library.TOP. Wechseln jede Saison. */
    private static final int[] LEAGUE_IDS = {9380, 9534, 9392, 9540};
    /** Eine Seite der Mediathek; league = null, wenn dort alle Ligen gemischt sind. */
    private static final class Page {
        final String site, path, kind, league;

        Page(String site, String path, String kind, String league) {
            this.site = site;
            this.path = path;
            this.kind = kind;
            this.league = league;
        }
    }

    private static final long POLL_MS = 500;
    /** Leere Seiten nach 12 s aufgeben; fertig, wenn 2 s lang nichts mehr dazukommt. */
    private static final int MAX_EMPTY = 24, SETTLED = 4, MAX_POLLS = 80;
    private static final int OTHERS = 4; // so viel mal mehr laden, wenn alle Ligen gemischt sind

    private final Activity activity;
    private final FrameLayout holder;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final String script;
    private final List<Item> live = new ArrayList<>();
    private List<Page> pages = new ArrayList<>();
    private WebView web;
    private int page, polls, unchanged, limit;
    private boolean anything, ready;
    private List<Item> current = new ArrayList<>();

    Feed(Activity activity, FrameLayout holder, Listener listener) {
        this.activity = activity;
        this.holder = holder;
        this.listener = listener;
        script = Assets.read(activity, "medien.js");
    }

    /** Das Wichtigste zuerst; die uebrigen Ligen (fuer Ligen und Suche) am Schluss. */
    private static List<Page> pages(List<Tournament> tournaments) {
        List<Page> all = new ArrayList<>();
        all.add(new Page(Item.SWISS, ALL + "/play", Item.LIVE, null));
        for (int i = 0; i < LEAGUE_IDS.length; i++) {
            String path = "/league/" + LEAGUE_IDS[i], league = Library.TOP.get(i);
            all.add(new Page(Item.SWISS, path + "/fixtures", Item.PLANNED, league));
            all.add(new Page(Item.SWISS, path + "/highlights", Item.HIGHLIGHT, league));
        }
        all.add(new Page(Item.SWISS, ALL, Item.LIVE, null));
        for (Tournament t : tournaments) {
            String path = "/league-organizer/" + t.id;
            if (t.hasFixtures()) all.add(new Page(Item.IFF, path + "/games", Item.PLANNED, t.name));
            if (!t.hasVideos()) continue;
            all.add(new Page(Item.IFF, path + "/highlights", Item.HIGHLIGHT, t.name));
            all.add(new Page(Item.IFF, path + "/replays", Item.REPLAY, t.name));
        }
        all.add(new Page(Item.SWISS, ALL + "/planned", Item.PLANNED, null));
        all.add(new Page(Item.SWISS, ALL + "/highlights", Item.HIGHLIGHT, null));
        all.add(new Page(Item.SWISS, ALL + "/replays", Item.REPLAY, null));
        return all;
    }

    /** limit: so viele Videos pro Seite genuegen. */
    void load(int limit, List<Tournament> tournaments) {
        if (web != null) return;
        pages = pages(tournaments);
        this.limit = limit;
        anything = false;
        live.clear();
        web = new WebView(activity);
        web.setFocusable(false);
        web.getSettings().setBlockNetworkImage(true); // wir lesen nur die Angaben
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
        Page p = pages.get(page);
        String path = p.path;
        handler.postDelayed(this::poll, POLL_MS);
        if (page == 0 || !p.site.equals(pages.get(page - 1).site)) {
            web.loadUrl(p.site + path);
            return;
        }
        // Innerhalb der Webseite wechseln ist viel schneller, als sie jedes Mal neu zu laden.
        web.evaluateJavascript("(function(){try{window.next.router.push('" + path + "');return true}catch(e){return false}})()",
                moved -> { if (web != null && !"true".equals(moved)) web.loadUrl(p.site + path); });
    }

    private void poll() {
        WebView asked = web;
        String site = pages.get(page).site, path = pages.get(page).path;
        web.evaluateJavascript("location.href.indexOf('" + site + path + "') === 0 && location.pathname === '" + path + "' ? " + script.trim().replaceAll(";$", "") + " : null", value -> {
            if (web == null || web != asked) return;
            List<Item> found = read(value);
            if (current.isEmpty() && !found.isEmpty() && !isLivePage()) {
                listener.loaded(pages.get(page).kind, pages.get(page).league, found); // die ersten sofort zeigen
            }
            unchanged = ready && found.size() == current.size() ? unchanged + 1 : 0;
            current = found;
            boolean enough = !isLivePage() && found.size() >= (pages.get(page).league == null ? OTHERS * limit : limit);
            if (++polls == MAX_EMPTY && !ready && !path.equals(web.getUrl() == null ? "" : web.getUrl().replace(site, ""))) {
                web.loadUrl(site + path); // der schnelle Wechsel hat nicht geklappt
            }
            if (unchanged >= SETTLED || enough || polls >= (ready ? MAX_POLLS : 2 * MAX_EMPTY)) done();
            else handler.postDelayed(this::poll, POLL_MS);
        });
    }

    private boolean isLivePage() { return pages.get(page).kind.equals(Item.LIVE); }

    private void done() {
        anything |= ready;
        if (isLivePage()) {
            for (Item i : current) if (i.kind.equals(Item.LIVE)) live.add(i);
            listener.loaded(Item.LIVE, null, live);
        } else if (!current.isEmpty()) {
            listener.loaded(pages.get(page).kind, pages.get(page).league, current);
        }
        if (page + 1 < pages.size()) {
            open(page + 1);
        } else {
            stop();
            listener.finished(anything);
        }
    }

    private List<Item> read(String value) {
        List<Item> list = new ArrayList<>();
        ready = false;
        try {
            Object text = new JSONTokener(value).nextValue();
            if (!(text instanceof String)) return list;
            JSONObject answer = new JSONObject((String) text);
            ready = answer.getBoolean("da");
            JSONArray a = answer.getJSONArray("liste");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String league = pages.get(page).league;
                if (league != null) o.put("liga", league); // auf den Ligaseiten fehlt sie bei den Highlights
                if (pages.get(page).site.equals(Item.IFF)) o.put("iff", true);
                // Auf den Startseiten zaehlen nur laufende Streams, darum dort keine Art.
                list.add(new Item(o, isLivePage() ? "" : pages.get(page).kind));
            }
        } catch (JSONException e) {
            Log.w("UnihockeyTV", "Mediathek nicht lesbar", e);
        }
        return list;
    }
}
