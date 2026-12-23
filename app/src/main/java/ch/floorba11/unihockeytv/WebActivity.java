package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Gravity;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Webseite im Vollbild; das Steuerkreuz bewegt einen Mauszeiger, OK klickt.
 * Mit dem Extra "video" (Kennung im Vorschaubild) startet sie dieses Video: OK haelt an, links/rechts spult.
 * Runter wechselt die Bildart, falls das Bild schwarz bleibt. Startet kein Video, bleibt die normale Webseite mit Mauszeiger.
 */
public class WebActivity extends Activity {
    private FrameLayout root;
    private WebView web;
    private View cursor;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private float x, y;
    private static final int OFF = 0, STARTING = 1, PLAYING = 2;
    private static final int POLL_MS = 500, MAX_POLLS = 100, MAX_TAPS = 4;
    private int mode = OFF;
    private int polls, loginSeen, taps;
    private boolean plain; // Video per CSS vergroessern statt Vollbild der Webseite
    private String playerScript;
    private TextView cover, osd;
    private final Runnable poll = this::pollPlayer;
    private final Runnable hideOsd = () -> osd.setVisibility(View.GONE);
    private final Runnable hideCursor = () -> cursor.setVisibility(View.INVISIBLE);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        root.addView(web, match());

        cursor = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(Color.argb(200, 220, 30, 45));
        dot.setStroke(dp(2), Color.WHITE);
        cursor.setBackground(dot);
        root.addView(cursor, new FrameLayout.LayoutParams(dp(20), dp(20)));
        cover = label(20, Color.BLACK, match());
        String title = getIntent().getStringExtra("title");
        cover.setText((title == null ? "" : title + "\n") + "Video wird gestartet …");
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        op.bottomMargin = dp(36);
        osd = label(20, Color.argb(200, 8, 22, 38), op);
        osd.setPadding(dp(20), dp(10), dp(20), dp(10));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String scheme = r.getUrl().getScheme();
                return !"https".equals(scheme) && !"http".equals(scheme); // keine fremden Apps oeffnen
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                finish(); // zu wenig Speicher: zurueck zur Uebersicht statt Absturz
                return true;
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) Toast.makeText(WebActivity.this,
                        "Seite nicht erreichbar. WLAN pruefen.", Toast.LENGTH_LONG).show();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                if (fullscreen != null) { cb.onCustomViewHidden(); return; }
                fullscreen = view;
                fullscreenCallback = cb;
                root.addView(view, 1, match());
                web.setVisibility(View.INVISIBLE);
                hideSoon();
            }

            @Override
            public void onHideCustomView() { leaveFullscreen(); }

            @Override
            public void onPermissionRequest(PermissionRequest r) {
                for (String res : r.getResources()) {
                    if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(res)) {
                        r.grant(new String[]{res}); // kopiergeschuetzte Videos
                        return;
                    }
                }
                r.deny();
            }
        });

        root.post(() -> { x = root.getWidth() / 2f; y = root.getHeight() / 2f; placeCursor(); });
        web.loadUrl(getIntent().getStringExtra("url"));
        String marker = getIntent().getStringExtra("video");
        if (marker != null) {
            playerScript = Assets.read(this, "player.js").replace("%MARKE%", marker);
            mode = STARTING;
            s.setBlockNetworkImage(true); // schneller; Bilder braucht nur die sichtbare Webseite
            cover.setVisibility(View.VISIBLE);
            root.postDelayed(poll, POLL_MS);
        }
    }

    private void pollPlayer() {
        web.evaluateJavascript(playerScript.replace("%ART%", plain ? "einfach" : "voll"), value -> {
            if (mode == OFF || isDestroyed()) return;
            if ("\"tippen\"".equals(value)) {
                if (++taps > MAX_TAPS) plain = true;
                else if (taps % 2 == 1) tapCenter(); // dazwischen dem Vollbild Zeit lassen
            } else if ("\"video\"".equals(value)) {
                taps = 0;
                if (mode == STARTING) {
                    mode = PLAYING;
                    web.getSettings().setBlockNetworkImage(false);
                    cover.setVisibility(View.GONE);
                    showOsd("OK: Pause   ◀ ▶: 10 Sekunden   ▼: Bild schwarz?   ▲: Webseite   Zurück: Übersicht", 6000);
                }
            } else if (mode == STARTING) {
                // Der Dialog kann kurz erscheinen, bevor die Anmeldung geladen ist.
                loginSeen = "\"login\"".equals(value) ? loginSeen + 1 : 0;
                if (loginSeen >= 8) {
                    showWebsite("Bitte einmal anmelden. Danach das Spiel nochmals auswählen.");
                    return;
                }
                if (++polls >= MAX_POLLS) {
                    showWebsite("Video nicht gefunden. Bitte auf der Webseite starten.");
                    return;
                }
            }
            // Weiter pruefen: Der Player kann sein Video-Element austauschen.
            root.postDelayed(poll, mode == PLAYING && taps == 0 ? 3000 : POLL_MS);
        });
    }

    /** Zurueck zur normalen Bedienung mit Mauszeiger. */
    private void showWebsite(String hint) {
        mode = OFF;
        root.removeCallbacks(poll);
        cover.setVisibility(View.GONE);
        web.getSettings().setBlockNetworkImage(false);
        leaveFullscreen();
        web.evaluateJavascript("document.documentElement.removeAttribute('data-tv')", null);
        placeCursor();
        showOsd(hint, 8000);
    }

    private void videoKey(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (e.getRepeatCount() == 0) video("if (l) l.toggleAttribute('paused'); else if (v.paused) v.play(); else v.pause();");
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                seek(e.getRepeatCount() > 5 ? -60 : -10);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                seek(e.getRepeatCount() > 5 ? 60 : 10);
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                showWebsite("Webseite mit Mauszeiger");
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (e.getRepeatCount() == 0) switchPicture();
                break;
            default:
        }
    }

    /** Andere Bildart; die technischen Angaben helfen bei der Fehlersuche per Foto. */
    private void switchPicture() {
        plain = !plain;
        taps = 0;
        root.removeCallbacks(poll);
        pollPlayer();
        web.evaluateJavascript("(function(){var v = window.__tv && window.__tv.bild; if (!v) return '';"
                + "var q = v.getVideoPlaybackQuality ? v.getVideoPlaybackQuality() : {};"
                + "return v.localName + ' ' + (v.videoWidth || v.width) + 'x' + (v.videoHeight || v.height)"
                + "+ ', Bilder ' + q.totalVideoFrames + ', verloren ' + q.droppedVideoFrames;})()", value -> showOsd(
                "Bildart " + (plain ? 2 : 1) + "   (" + value.replace("\"", "") + ")", 8000));
    }

    private void tapCenter() {
        View target = fullscreen != null ? fullscreen : web;
        long start = SystemClock.uptimeMillis();
        float tx = root.getWidth() / 2f, ty = root.getHeight() / 2f;
        touch(target, start, MotionEvent.ACTION_DOWN, tx, ty);
        target.postDelayed(() -> touch(target, start, MotionEvent.ACTION_UP, tx, ty), 60);
    }

    private void seek(int seconds) {
        video("var s = v.seekable; if (!l && s && s.length) v.currentTime = Math.max(s.start(0),"
                + "Math.min(s.end(s.length - 1) - 1, v.currentTime + (" + seconds + ")));");
    }

    /** Fuehrt einen Befehl auf dem Video aus und zeigt danach Zustand und Zeit. */
    private void video(String command) {
        web.evaluateJavascript("(function(){var v = window.__tv && window.__tv.bild, l = window.__tv && window.__tv.live; if (!v) return '';"
                + command
                + "function t(x){x = Math.floor(x); var h = Math.floor(x / 3600), m = Math.floor(x / 60) % 60, s = x % 60;"
                + "return (h ? h + ':' + (m < 10 ? '0' : '') : '') + m + ':' + (s < 10 ? '0' : '') + s;}"
                + "if (l) return l.hasAttribute('paused') ? 'Pause' : 'Live';"
                + "return (v.paused ? 'Pause' : 'Läuft') + '   ' + t(v.currentTime)"
                + "+ (isFinite(v.duration) ? ' / ' + t(v.duration) : '');})()", value -> {
            if (mode == PLAYING && value != null && value.length() > 2) {
                showOsd(value.substring(1, value.length() - 1), 2500);
            }
        });
    }

    private void showOsd(String text, long ms) {
        osd.setText(text);
        osd.setVisibility(View.VISIBLE);
        osd.removeCallbacks(hideOsd);
        osd.postDelayed(hideOsd, ms);
    }

    private TextView label(int sp, int background, FrameLayout.LayoutParams p) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(background);
        t.setVisibility(View.GONE);
        root.addView(t, p);
        return t;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (mode != OFF && e.getKeyCode() != KeyEvent.KEYCODE_BACK
                && e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP && e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN
                && e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_MUTE) {
            if (down && mode == PLAYING) videoKey(e);
            return true;
        }
        float step = dp(Math.min(8 + e.getRepeatCount() * 2, 32));
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:  if (down) move(-step, 0); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) move(step, 0);  return true;
            case KeyEvent.KEYCODE_DPAD_UP:    if (down) move(0, -step); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:  if (down) move(0, step);  return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (down && e.getRepeatCount() == 0) tap();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (!down && !e.isCanceled()) back();
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    private void move(float dx, float dy) {
        float ny = y + dy;
        // Am oberen und unteren Rand wird die Seite gescrollt.
        if (fullscreen == null && (ny < 0 || ny > root.getHeight())) scroll(dy > 0 ? -1f : 1f);
        x = Math.max(0, Math.min(root.getWidth() - 1, x + dx));
        y = Math.max(0, Math.min(root.getHeight() - 1, ny));
        placeCursor();
    }

    private void placeCursor() {
        cursor.setX(x - dp(10));
        cursor.setY(y - dp(10));
        cursor.setVisibility(View.VISIBLE);
        hideSoon();
    }

    private void hideSoon() {
        cursor.removeCallbacks(hideCursor);
        cursor.postDelayed(hideCursor, 4000);
    }

    /** Mausrad-Ereignis: scrollt auch Bereiche innerhalb der Seite. */
    private void scroll(float amount) {
        long now = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = x;
        c.y = y;
        c.setAxisValue(MotionEvent.AXIS_VSCROLL, amount);
        MotionEvent m = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
                new MotionEvent.PointerProperties[]{p}, new MotionEvent.PointerCoords[]{c},
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        web.dispatchGenericMotionEvent(m);
        m.recycle();
    }

    private void tap() {
        placeCursor();
        View target = fullscreen != null ? fullscreen : web;
        target.requestFocus();
        long start = SystemClock.uptimeMillis();
        float tx = x, ty = y;
        touch(target, start, MotionEvent.ACTION_DOWN, tx, ty);
        target.postDelayed(() -> touch(target, start, MotionEvent.ACTION_UP, tx, ty), 60);
    }

    private void touch(View target, long start, int action, float tx, float ty) {
        MotionEvent m = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, tx, ty, 0);
        m.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        target.dispatchTouchEvent(m);
        m.recycle();
    }

    private void back() {
        if (mode != OFF) finish();
        else if (fullscreen != null) leaveFullscreen();
        else if (web.canGoBack()) web.goBack();
        else finish();
    }

    private void leaveFullscreen() {
        if (fullscreen == null) return;
        root.removeView(fullscreen);
        fullscreen = null;
        web.setVisibility(View.VISIBLE);
        WebChromeClient.CustomViewCallback cb = fullscreenCallback;
        fullscreenCallback = null;
        if (cb != null) cb.onCustomViewHidden();
    }

    @Override
    protected void onPause() {
        web.onPause();
        CookieManager.getInstance().flush(); // Login behalten
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onDestroy() {
        mode = OFF;
        cursor.removeCallbacks(hideCursor);
        osd.removeCallbacks(hideOsd);
        root.removeCallbacks(poll);
        root.removeView(web);
        web.destroy();
        super.onDestroy();
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
