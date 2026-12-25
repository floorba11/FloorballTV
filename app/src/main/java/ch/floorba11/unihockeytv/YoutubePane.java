package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebView;

import org.json.JSONObject;

/** Livestreams und Aufzeichnungen der deutschen Bundesliga im eingebetteten Player von YouTube. */
final class YoutubePane extends Pane {
    /** So muss sich eine App laut YouTube beim eingebetteten Player ausweisen. */
    private static final String ORIGIN = "https://ch.floorba11.unihockeytv";
    private static final String API = "https://www.youtube.com/iframe_api";
    private static final long POLL_MS = 500, LOOKUP_MS = 30_000, START_MS = 40_000;
    private static final int ENDED = 0, PLAYING = 1, PAUSED = 2, BUFFERING = 3;
    /** Link zum Stream auf der Spielseite des Saisonmanagers. */
    private static final String FIND_LINK = "(function(){var a=[].filter.call(document.querySelectorAll('a[target=\"_blank\"]'),"
            + "function(a){return /youtu|twitch|sporteurope/.test(a.href)&&!/floorballdeutschland\\/?$/.test(a.href)})[0];"
            + "return JSON.stringify({link:a?a.href:''})})()";

    private final Runnable poll = this::poll, find = this::find;
    private WebView web;
    private String link;
    private JSONObject state = new JSONObject();
    private boolean sound = true, playing = true, started;
    private long deadline;

    YoutubePane(Activity a, Bundle clip, Host host) {
        super(a, clip, host);
        link = text("link");
    }

    @Override
    void start() {
        if (!link.isEmpty()) {
            open();
            return;
        }
        deadline = System.currentTimeMillis() + LOOKUP_MS;
        web = openWeb(new Client());
        web.getSettings().setBlockNetworkImage(true);
        web.loadUrl(text("url"));
        postDelayed(find, POLL_MS);
    }

    private void find() {
        if (web == null) return;
        web.evaluateJavascript(FIND_LINK, value -> {
            if (isClosed()) return;
            link = parse(value).optString("link");
            if (!link.isEmpty()) {
                close();
                open();
            } else if (System.currentTimeMillis() > deadline) {
                host.failed(YoutubePane.this, null, "Für dieses Spiel ist noch kein Livestream verlinkt.");
            } else {
                postDelayed(find, POLL_MS);
            }
        });
    }

    private void open() {
        String video = Bundesliga.youtube(link);
        if (video.isEmpty()) { // Kanal eines Vereins oder ein anderer Anbieter
            fail("Dieser Stream läuft nur auf einer Webseite.");
            return;
        }
        deadline = System.currentTimeMillis() + START_MS;
        web = openWeb(new Client());
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.loadDataWithBaseURL(ORIGIN + "/", Assets.read(activity, "youtube.html").replace("%VIDEO%", video)
                .replace("%API%", clip.getString("api", API)), "text/html", "utf-8", null);
        setSound(sound);
        postDelayed(poll, POLL_MS);
    }

    private void poll() {
        if (web == null) return;
        web.evaluateJavascript("typeof stand === 'function' ? stand() : ''", value -> {
            if (isClosed()) return;
            state = parse(value);
            int s = state.optInt("s", -1), error = state.optInt("e");
            if (s == PLAYING && !started) {
                started = true;
                setSound(sound);
                showVideo();
            }
            if (started) showSpinner(s == BUFFERING);
            if (error != 0 || !started && System.currentTimeMillis() > deadline) {
                Log.w("UnihockeyTV", "YouTube: Fehler " + error + ", Zustand " + s);
                fail("YouTube spielt dieses Video hier nicht ab.");
            } else if (s == ENDED) {
                host.ended(this);
            } else {
                postDelayed(poll, POLL_MS);
            }
        });
    }

    private void fail(String message) {
        Intent page = new Intent(activity, WebActivity.class).putExtra("url", link.startsWith("https://") ? link : text("url"));
        host.failed(this, page, message);
    }

    private void run(String js) { if (web != null) web.evaluateJavascript(js, null); }

    @Override
    void setSound(boolean on) {
        sound = on;
        run("typeof sound === 'function' && sound(" + on + ")");
    }

    @Override
    boolean isReady() { return started; }

    @Override
    boolean isPlaying() { return playing; }

    @Override
    void setPlaying(boolean on) {
        playing = on;
        run("typeof play === 'function' && play(" + on + ")");
    }

    @Override
    boolean seek(int seconds) {
        if (!started) return false;
        run("jump(" + seconds + ")");
        return true;
    }

    @Override
    boolean isLive() { return state.optBoolean("l"); }

    @Override
    long position() { return started ? (long) (state.optDouble("t", 0) * 1000) : UNKNOWN; }

    @Override
    long duration() { return !started || isLive() || state.optDouble("d", 0) <= 0 ? UNKNOWN : (long) (state.optDouble("d") * 1000); }

    @Override
    String details() { return "YouTube, " + state.optString("q", "?") + (state.optInt("s") == PAUSED ? ", Pause" : ""); }

    private void close() {
        if (web == null) return;
        removeView(web);
        web.destroy();
        web = null;
    }

    @Override
    void release() {
        super.release();
        removeCallbacks(poll);
        removeCallbacks(find);
        close();
    }
}
