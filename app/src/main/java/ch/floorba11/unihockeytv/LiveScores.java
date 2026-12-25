package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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

/** Holt Resultat und Spieluhr der laufenden Spiele, Spiel um Spiel, solange der Startbildschirm oder die Spielauswahl offen ist. */
final class LiveScores {
    interface Listener { void scoresChanged(); }

    private static final long POLL_MS = 500, PAUSE_MS = 20_000, GERMAN_MS = 30 * 60_000;
    /** Steht fuer die Seite «Heute live», auf der alle Spiele der Bundesliga stehen. */
    private static final Item GERMAN_PAGE = germanPage();
    private static final int MAX_POLLS = 40, PASS_POLLS = 12; // so lange auf die Angaben zum Pass warten

    private final Activity activity;
    private final FrameLayout holder;
    private final Library library;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final String script, germanScript;
    private List<Item> games = new ArrayList<>();
    private Runnable afterFirstRound;
    private WebView web;
    private int index, polls, sincePage;
    private long germanLoaded = -GERMAN_MS;
    private Bundesliga bundesliga;
    private String site = "";

    LiveScores(Activity activity, FrameLayout holder, Library library, Listener listener) {
        this.activity = activity;
        this.holder = holder;
        this.library = library;
        this.listener = listener;
        script = Assets.read(activity, "spielstand.js");
        germanScript = Assets.read(activity, "bundesliga.js");
    }

    private static Item germanPage() {
        try {
            return new Item(new JSONObject().put("de", true), Item.PLANNED);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    void setBundesliga(Bundesliga b) { bundesliga = b; }

    /** Eine Runde, danach then; ohne then laeuft es Runde um Runde weiter. */
    void start(Runnable then) {
        stop();
        afterFirstRound = then;
        round();
    }

    void stop() {
        handler.removeCallbacksAndMessages(null);
        close();
    }

    private void close() {
        if (web == null) return;
        holder.removeView(web);
        web.destroy();
        web = null;
    }

    private void round() {
        games = library.currentGames();
        // Der erste Durchgang soll schnell sein; die Paesse kommen danach.
        boolean german = library.hasGermanGame();
        if (afterFirstRound == null) {
            games.addAll(library.gamesWithoutPassInfo());
            german |= SystemClock.elapsedRealtime() - germanLoaded >= GERMAN_MS;
        }
        if (german && bundesliga != null) games.add(GERMAN_PAGE);
        index = 0;
        if (games.isEmpty()) roundDone();
        else next();
    }

    private void roundDone() {
        Runnable then = afterFirstRound;
        afterFirstRound = null;
        if (then != null) {
            close(); // nur eine verdeckte Webseite gleichzeitig
            then.run();
            return;
        }
        if (games.isEmpty()) close();
        handler.postDelayed(this::round, PAUSE_MS);
    }

    private void next() {
        if (index >= games.size()) {
            roundDone();
            return;
        }
        polls = sincePage = 0;
        Item game = games.get(index);
        String url = game.german ? Item.GERMANY + "/live" : game.gameUrl(), path = url.replaceFirst("^https://[^/]+", "");
        boolean sameSite = url.startsWith(site) && !site.isEmpty();
        site = game.german ? Item.GERMANY : game.iff ? Item.IFF : Item.SWISS;
        if (web == null || !sameSite) {
            if (web == null) open();
            web.loadUrl(url);
            polls = -MAX_POLLS; // die Seite ganz zu laden dauert laenger als der Wechsel darin
        } else if (!game.german) { // «Heute live» erneuert sich selbst
            WebView asked = web;
            web.evaluateJavascript("(function(){try{window.next.router.push('" + path + "');return true}catch(e){return false}})()",
                    moved -> { if (web == asked && web != null && !"true".equals(moved)) web.loadUrl(url); });
        }
        handler.postDelayed(this::poll, POLL_MS);
    }

    private void poll() {
        WebView asked = web;
        if (asked == null) return;
        Item game = games.get(index);
        asked.evaluateJavascript(game.german ? germanScript : script.replace("%SPIEL%", String.valueOf(game.json.optInt("spiel"))), value -> {
            if (web != asked) return;
            try {
                Object text = new JSONTokener(value).nextValue();
                if (game.german && text instanceof String && !((String) text).isEmpty()) {
                    List<Item> found = bundesliga.live(new JSONArray((String) text));
                    Log.i("UnihockeyTV", "Bundesliga: " + found.size() + " Eintraege");
                    germanLoaded = SystemClock.elapsedRealtime();
                    library.germanLive(found);
                    listener.scoresChanged();
                    polls = MAX_POLLS;
                } else if (text instanceof String && !((String) text).isEmpty()) {
                    JSONObject state = new JSONObject((String) text);
                    boolean complete = !game.mayNeedPass() || state.getJSONObject("paesse").length() > 0;
                    if (complete || ++sincePage >= PASS_POLLS) {
                        Log.i("UnihockeyTV", "Spielstand " + game.json.optInt("spiel") + ": " + text);
                        library.score(game, state);
                        listener.scoresChanged();
                        polls = MAX_POLLS;
                    }
                }
            } catch (JSONException e) {
                Log.w("UnihockeyTV", "Spielstand nicht lesbar", e);
            }
            if (++polls < MAX_POLLS) {
                handler.postDelayed(this::poll, POLL_MS);
            } else {
                // Nichts gefunden: als geprueft merken, sonst kaeme das Spiel jede Runde wieder.
                if (polls == MAX_POLLS && !game.isPassChecked(PAUSE_MS)) library.passUnknown(game);
                if (game.german) germanLoaded = SystemClock.elapsedRealtime(); // auch nach einem Fehlschlag erst spaeter wieder
                index++;
                next();
            }
        });
    }

    private void open() {
        web = new WebView(activity);
        web.setFocusable(false);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setBlockNetworkImage(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !"https".equals(r.getUrl().getScheme());
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                // Kurz nach dem Einschalten ist das WLAN oft noch nicht verbunden.
                if (r.isForMainFrame()) handler.postDelayed(() -> { if (web == v) v.reload(); }, 3000);
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                stop();
                return true;
            }
        });
        holder.addView(web, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }
}
