package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ViewGroup;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.List;

/** Holt Resultat und Spieluhr der laufenden Spiele, Spiel um Spiel, solange der Startbildschirm offen ist. */
final class LiveScores {
    interface Listener { void scoresChanged(); }

    private static final String SITE = "https://myapp.swissunihockey.ch";
    private static final long POLL_MS = 500, PAUSE_MS = 20_000;
    private static final int MAX_POLLS = 40;

    private final Activity activity;
    private final FrameLayout holder;
    private final Library library;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final String script;
    private List<Integer> games = new ArrayList<>();
    private Runnable afterFirstRound;
    private WebView web;
    private int index, polls;

    LiveScores(Activity activity, FrameLayout holder, Library library, Listener listener) {
        this.activity = activity;
        this.holder = holder;
        this.library = library;
        this.listener = listener;
        script = Assets.read(activity, "spielstand.js");
    }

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
        index = 0;
        if (games.isEmpty()) roundDone();
        else next();
    }

    private void roundDone() {
        if (!games.isEmpty()) listener.scoresChanged(); // auch damit die Minute weiterlaeuft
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
        polls = 0;
        String path = "/game-view/" + games.get(index);
        if (web == null) {
            open();
            web.loadUrl(SITE + path);
        } else {
            WebView asked = web;
            web.evaluateJavascript("(function(){try{window.next.router.push('" + path + "');return true}catch(e){return false}})()",
                    moved -> { if (web == asked && web != null && !"true".equals(moved)) web.loadUrl(SITE + path); });
        }
        handler.postDelayed(this::poll, POLL_MS);
    }

    private void poll() {
        WebView asked = web;
        if (asked == null) return;
        int game = games.get(index);
        asked.evaluateJavascript(script.replace("%SPIEL%", String.valueOf(game)), value -> {
            if (web != asked) return;
            try {
                Object text = new JSONTokener(value).nextValue();
                if (text instanceof String && !((String) text).isEmpty()) {
                    Log.i("UnihockeyTV", "Spielstand " + game + ": " + text);
                    library.score(game, new JSONObject((String) text));
                    polls = MAX_POLLS;
                }
            } catch (JSONException e) {
                Log.w("UnihockeyTV", "Spielstand nicht lesbar", e);
            }
            if (++polls < MAX_POLLS) {
                handler.postDelayed(this::poll, POLL_MS);
            } else {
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
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                stop();
                return true;
            }
        });
        holder.addView(web, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }
}
