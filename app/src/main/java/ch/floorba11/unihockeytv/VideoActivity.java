package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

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

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.Locale;

/**
 * Spielt ein Video der Mediathek im eigenen Player: Eine verdeckte Webseite (mit der gespeicherten Anmeldung) nennt
 * die Adresse, danach wird sie geschlossen. So kann nichts anderes auf der Seite mitlaufen.
 * Klappt das nicht, uebernimmt die Webseite selbst (WebActivity).
 */
@OptIn(markerClass = UnstableApi.class)
public class VideoActivity extends Activity implements Player.Listener {
    private static final long POLL_MS = 400, LOOKUP_MS = 40_000;
    private static final int LOGIN_POLLS = 8, OSD_MS = 3500;

    private FrameLayout root;
    private WebView web;
    private SurfaceView surface;
    private ImageView still;
    private ProgressBar spinner, bar;
    private LinearLayout osd;
    private TextView osdTitle, osdText;
    private ExoPlayer player;
    private String script;
    private boolean live, handedOver;
    private int loginSeen;
    private long lookupEnds;
    private final Runnable lookup = this::lookup, hideOsd = this::hideOsd, tick = this::tick;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Ui ui = new Ui(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL, Gravity.CENTER));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) fit(); });

        still = new ImageView(this); // Vorschaubild, bis das Video laeuft
        still.setScaleType(ImageView.ScaleType.CENTER_CROP);
        still.setBackgroundColor(Color.BLACK);
        still.setColorFilter(Color.argb(150, 0, 0, 0));
        Images.into(still, extra("image"), ui.dp(640));
        root.addView(still, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        spinner = new ProgressBar(this);
        root.addView(spinner, new FrameLayout.LayoutParams(ui.dp(56), ui.dp(56), Gravity.CENTER));

        osd = new LinearLayout(this);
        osd.setOrientation(LinearLayout.VERTICAL);
        osd.setPadding(ui.dp(48), ui.dp(24), ui.dp(48), ui.dp(28));
        osd.setBackgroundColor(Color.argb(170, 0, 0, 0));
        osdTitle = ui.text(extra("title"), 20, Color.WHITE, true);
        osdText = ui.text("Video wird geladen …", 14, Color.argb(215, 255, 255, 255), false);
        osdText.setPadding(0, ui.dp(4), 0, ui.dp(8));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        osd.addView(osdTitle);
        osd.addView(osdText);
        osd.addView(bar, new LinearLayout.LayoutParams(Ui.FILL, ui.dp(6)));
        bar.setVisibility(View.INVISIBLE);
        root.addView(osd, new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.BOTTOM));
        setContentView(root);

        script = Assets.read(this, "quelle.js").replace("%MEDIUM%", String.valueOf(getIntent().getIntExtra("medium", 0)));
        lookupEnds = System.currentTimeMillis() + LOOKUP_MS;
        openPage();
    }

    private String extra(String name) {
        String s = getIntent().getStringExtra(name);
        return s == null ? "" : s;
    }

    // ---- Adresse des Videos suchen ----

    private void openPage() {
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setBlockNetworkImage(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setFocusable(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String scheme = r.getUrl().getScheme();
                return !"https".equals(scheme) && !"http".equals(scheme);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String path = String.valueOf(r.getUrl().getPath());
                // Die Seite soll selbst nichts abspielen, sonst hoert man es und es bremst.
                return path.matches(".*\\.(m3u8|mpd|mp4|m4s|ts|webm)$") ? new WebResourceResponse("text/plain", "utf-8",
                        403, "Blocked", Collections.emptyMap(), new ByteArrayInputStream(new byte[0])) : null;
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                finish();
                return true;
            }
        });
        root.addView(web, 0, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL)); // hinter dem Vorschaubild
        web.loadUrl(extra("url"));
        root.postDelayed(lookup, POLL_MS);
    }

    private void lookup() {
        WebView asked = web;
        if (asked == null) return;
        asked.evaluateJavascript(script, value -> {
            if (web != asked || isFinishing()) return;
            JSONObject o = parse(value);
            String url = o.optString("url"), reason = o.optString("grund");
            if (!url.isEmpty()) {
                closePage();
                play(url, o.optBoolean("live"));
                return;
            }
            // Der Anmeldedialog kann kurz erscheinen, bevor die Anmeldung geladen ist.
            loginSeen = reason.equals("login") ? loginSeen + 1 : 0;
            if (loginSeen >= LOGIN_POLLS || reason.equals("abo")) handOver(reason);
            else if (System.currentTimeMillis() > lookupEnds) handOver("nicht gefunden");
            else {
                if (reason.equals("wartet")) osdText.setText("Der Livestream beginnt in Kürze …");
                root.postDelayed(lookup, POLL_MS);
            }
        });
    }

    private static JSONObject parse(String value) {
        try {
            Object text = new JSONTokener(value).nextValue();
            if (text instanceof String) return new JSONObject((String) text);
        } catch (JSONException e) {
            Log.w("UnihockeyTV", "Spielseite nicht lesbar", e);
        }
        return new JSONObject();
    }

    private void closePage() {
        if (web == null) return;
        root.removeView(web);
        web.destroy();
        web = null;
    }

    /** Anmeldung, Abo oder unbekannter Aufbau: Die Webseite uebernimmt. */
    private void handOver(String reason) {
        if (handedOver || isFinishing()) return;
        handedOver = true;
        Log.i("UnihockeyTV", "Webseite uebernimmt: " + reason);
        Intent i = new Intent(this, WebActivity.class).putExtras(getIntent());
        if (reason.equals("abo")) i.removeExtra("video"); // nur die Seite zeigen
        startActivity(i);
        finish();
    }

    // ---- Abspielen ----

    private void play(String url, boolean live) {
        this.live = live;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(WebSettings.getDefaultUserAgent(this))
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(Collections.singletonMap("Referer", "https://myapp.swissunihockey.ch/"));
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.parse(url));
        if (url.contains("m3u8") || url.contains("/hls?")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player = new ExoPlayer.Builder(this).setMediaSourceFactory(new DefaultMediaSourceFactory(http)).build();
        player.setVideoSurfaceView(surface);
        player.addListener(this);
        player.setMediaItem(item.build());
        player.setPlayWhenReady(true);
        player.prepare();
    }

    @Override
    public void onPlaybackStateChanged(int s) {
        spinner.setVisibility(s == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
        if (s == Player.STATE_ENDED) finish();
    }

    @Override
    public void onRenderedFirstFrame() {
        still.setVisibility(View.GONE);
        showOsd("OK: Pause    ◀ ▶: 10 Sekunden    ▲: Webseite    Zurück: Übersicht", 5000);
        Log.i("UnihockeyTV", "Erstes Bild: " + details());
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
        handOver(e.getErrorCodeName());
    }

    /** Bild so gross wie moeglich, ohne es zu verzerren. */
    private void fit() {
        VideoSize size = player == null ? VideoSize.UNKNOWN : player.getVideoSize();
        if (size.height == 0 || root.getWidth() == 0) return;
        float ratio = size.width * size.pixelWidthHeightRatio / size.height;
        int w = Math.min(root.getWidth(), Math.round(root.getHeight() * ratio));
        root.post(() -> surface.setLayoutParams(new FrameLayout.LayoutParams(w, Math.round(w / ratio), Gravity.CENTER)));
    }

    // ---- Fernbedienung ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || e.isSystem() && !KeyEvent.isMediaSessionKey(code)) return super.dispatchKeyEvent(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            startActivity(new Intent(this, WebActivity.class).putExtra("url", extra("url")));
            finish();
            return true;
        }
        if (player == null) return true;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (e.getRepeatCount() > 0) break;
                player.setPlayWhenReady(!player.getPlayWhenReady());
                showOsd(null, player.getPlayWhenReady() ? OSD_MS : Long.MAX_VALUE);
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                seek(e.getRepeatCount() > 5 ? -60 : -10);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                seek(e.getRepeatCount() > 5 ? 60 : 10);
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                showOsd(details(), 8000); // fuer die Fehlersuche per Foto
                break;
            default:
        }
        return true;
    }

    private void seek(int seconds) {
        if (!player.isCurrentMediaItemSeekable()) return;
        long end = player.getDuration(), to = Math.max(0, player.getCurrentPosition() + seconds * 1000L);
        player.seekTo(end == C.TIME_UNSET ? to : Math.min(to, Math.max(0, end - 1000)));
        showOsd(null, player.getPlayWhenReady() ? OSD_MS : Long.MAX_VALUE);
    }

    /** Leiste unten; ohne Text stehen Zustand und Zeit darin. */
    private void showOsd(String text, long ms) {
        osd.setTag(text);
        osd.setVisibility(View.VISIBLE);
        osd.removeCallbacks(hideOsd);
        if (ms != Long.MAX_VALUE) osd.postDelayed(hideOsd, ms);
        tick();
        if (text == null) Log.i("UnihockeyTV", "Stand: " + osdText.getText());
    }

    private void hideOsd() {
        osd.setVisibility(View.GONE);
        osd.removeCallbacks(tick);
    }

    private void tick() {
        osd.removeCallbacks(tick);
        if (player == null) return;
        long at = player.getCurrentPosition(), end = player.getDuration();
        boolean known = end != C.TIME_UNSET && !live;
        bar.setVisibility(known ? View.VISIBLE : View.INVISIBLE);
        if (known && end > 0) bar.setProgress((int) (1000 * at / end));
        String state = player.getPlayWhenReady() ? (live ? "Live" : "Läuft") : "Pause";
        osdText.setText(osd.getTag() != null ? (String) osd.getTag()
                : known ? state + "   " + clock(at) + " / " + clock(end) : state);
        osd.postDelayed(tick, 500);
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.GERMAN, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.GERMAN, "%d:%02d", s / 60, s % 60);
    }

    private String details() {
        Format f = player == null ? null : player.getVideoFormat();
        return f == null ? "Kein Bildformat" : f.width + "x" + f.height + ", " + f.sampleMimeType + ", "
                + f.codecs + ", " + Math.round(f.frameRate) + " Bilder/s";
    }

    @Override
    protected void onPause() {
        if (player != null) player.setPlayWhenReady(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        root.removeCallbacks(lookup);
        osd.removeCallbacks(tick);
        osd.removeCallbacks(hideOsd);
        closePage();
        if (player != null) player.release();
        player = null;
        super.onDestroy();
    }
}
