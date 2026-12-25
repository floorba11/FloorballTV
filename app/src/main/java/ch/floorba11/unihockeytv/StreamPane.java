package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceView;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.Collections;

/**
 * Video der Mediathek im eigenen Player: Eine verdeckte Webseite (mit der gespeicherten Anmeldung) nennt
 * die Adresse, danach wird sie geschlossen. So kann nichts anderes auf der Seite mitlaufen.
 * Klappt das nicht, uebernimmt die Webseite selbst (WebActivity).
 */
@OptIn(markerClass = UnstableApi.class)
final class StreamPane extends Pane implements Player.Listener {
    private static final long POLL_MS = 400, LOOKUP_MS = 40_000;
    private static final int LOGIN_POLLS = 8, SMALL_W = 1280, SMALL_H = 720;

    private final SurfaceView surface;
    private final String script;
    private final Runnable lookup = this::lookup;
    private WebView web;
    private ExoPlayer player;
    private boolean live, sound = true, small, started;
    private int loginSeen;
    private long lookupEnds;

    StreamPane(Activity a, Bundle clip, Host host) {
        super(a, clip, host);
        surface = new SurfaceView(a);
        addView(surface, 0, new LayoutParams(Ui.FILL, Ui.FILL, Gravity.CENTER));
        addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol || b - t != ob - ot) fit(); });
        script = Assets.read(a, "quelle.js").replace("%MEDIUM%", String.valueOf(clip.getInt("medium")));
    }

    // ---- Adresse des Videos suchen ----

    @Override
    void start() {
        lookupEnds = System.currentTimeMillis() + LOOKUP_MS;
        web = openWeb(new Client() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String path = String.valueOf(r.getUrl().getPath());
                // Die Seite soll selbst nichts abspielen, sonst hoert man es und es bremst.
                return path.matches(".*\\.(m3u8|mpd|mp4|m4s|ts|webm)$") ? new WebResourceResponse("text/plain", "utf-8",
                        403, "Blocked", Collections.emptyMap(), new ByteArrayInputStream(new byte[0])) : null;
            }
        });
        web.getSettings().setBlockNetworkImage(true);
        web.loadUrl(text("url"));
        postDelayed(lookup, POLL_MS);
    }

    private void lookup() {
        WebView asked = web;
        if (asked == null) return;
        asked.evaluateJavascript(script, value -> {
            if (web != asked || isClosed()) return;
            JSONObject o = parse(value);
            String url = o.optString("url"), reason = o.optString("grund");
            if (!url.isEmpty()) {
                closePage();
                play(url, o.optBoolean("live"));
                return;
            }
            // Der Anmeldedialog kann kurz erscheinen, bevor die Anmeldung geladen ist.
            loginSeen = reason.equals("login") ? loginSeen + 1 : 0;
            if (loginSeen >= LOGIN_POLLS || reason.equals("abo")) fail(reason);
            else if (System.currentTimeMillis() > lookupEnds) fail("nicht gefunden");
            else {
                if (reason.equals("wartet")) host.message(this, "Der Livestream beginnt in Kürze …");
                postDelayed(lookup, POLL_MS);
            }
        });
    }

    private void closePage() {
        if (web == null) return;
        removeView(web);
        web.destroy();
        web = null;
    }

    /** Anmeldung, Abo oder unbekannter Aufbau: Die Webseite uebernimmt. */
    private void fail(String reason) {
        if (isClosed()) return;
        Log.i("UnihockeyTV", "Webseite uebernimmt: " + reason);
        Intent page = new Intent(activity, WebActivity.class).putExtras(clip);
        if (reason.equals("abo")) page.removeExtra("video"); // nur die Seite zeigen
        host.failed(this, page, reason.equals("abo") ? "Für dieses Spiel brauchst du einen Pass."
                : reason.equals("login") ? "Für dieses Spiel musst du angemeldet sein." : "Dieses Video lässt sich hier nicht abspielen.");
    }

    // ---- Abspielen ----

    private void play(String url, boolean live) {
        this.live = live;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(WebSettings.getDefaultUserAgent(activity))
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(Collections.singletonMap("Referer", "https://myapp.swissunihockey.ch/"));
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.parse(url));
        if (url.contains("m3u8") || url.contains("/hls?")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player = new ExoPlayer.Builder(activity).setMediaSourceFactory(new DefaultMediaSourceFactory(http)).build();
        player.setVideoSurfaceView(surface);
        player.addListener(this);
        setSound(sound);
        setSmall(small);
        player.setMediaItem(item.build());
        player.setPlayWhenReady(true);
        player.prepare();
    }

    @Override
    void setSound(boolean on) {
        sound = on;
        if (player != null) player.setVolume(on ? 1 : 0);
    }

    @Override
    void setSmall(boolean on) {
        small = on;
        if (player == null) return;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setMaxVideoSize(on ? SMALL_W : Integer.MAX_VALUE, on ? SMALL_H : Integer.MAX_VALUE).build());
    }

    @Override
    public void onPlaybackStateChanged(int s) {
        showSpinner(s == Player.STATE_BUFFERING);
        if (s == Player.STATE_ENDED) host.ended(this);
    }

    @Override
    public void onRenderedFirstFrame() {
        if (started) return; // kommt auch nach dem Wechsel der Groesse
        started = true;
        showVideo();
    }

    @Override
    public void onVideoSizeChanged(VideoSize size) { fit(); }

    @Override
    public void onPlayerError(PlaybackException e) {
        Log.w("UnihockeyTV", "Player: " + e.getErrorCodeName());
        if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition();
            player.prepare();
            return;
        }
        fail(e.getErrorCodeName());
    }

    /** Bild so gross wie moeglich, ohne es zu verzerren. */
    private void fit() {
        VideoSize size = player == null ? VideoSize.UNKNOWN : player.getVideoSize();
        if (size.height == 0 || getWidth() == 0) return;
        float ratio = size.width * size.pixelWidthHeightRatio / size.height;
        int w = Math.min(getWidth(), Math.round(getHeight() * ratio));
        post(() -> surface.setLayoutParams(new LayoutParams(w, Math.round(w / ratio), Gravity.CENTER)));
    }

    @Override
    boolean isReady() { return player != null; }

    @Override
    boolean isLive() { return live; }

    @Override
    boolean isPlaying() { return player != null && player.getPlayWhenReady(); }

    @Override
    void setPlaying(boolean on) { if (player != null) player.setPlayWhenReady(on); }

    @Override
    boolean seek(int seconds) {
        if (player == null || !player.isCurrentMediaItemSeekable()) return false;
        long end = player.getDuration(), to = Math.max(0, player.getCurrentPosition() + seconds * 1000L);
        player.seekTo(end == C.TIME_UNSET ? to : Math.min(to, Math.max(0, end - 1000)));
        return true;
    }

    @Override
    long position() { return player == null ? UNKNOWN : player.getCurrentPosition(); }

    @Override
    long duration() { return player == null || live || player.getDuration() == C.TIME_UNSET ? UNKNOWN : player.getDuration(); }

    @Override
    String details() {
        Format f = player == null ? null : player.getVideoFormat();
        return f == null ? "Kein Bildformat" : f.width + "x" + f.height + ", " + f.sampleMimeType + ", "
                + f.codecs + ", " + Math.round(f.frameRate) + " Bilder/s";
    }

    @Override
    void release() {
        super.release();
        removeCallbacks(lookup);
        closePage();
        if (player != null) player.release();
        player = null;
    }
}
