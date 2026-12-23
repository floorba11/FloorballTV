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
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

/** Webseite im Vollbild; das Steuerkreuz bewegt einen Mauszeiger, OK klickt. */
public class WebActivity extends Activity {
    private FrameLayout root;
    private WebView web;
    private View cursor;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private float x, y;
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
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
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
        if (fullscreen != null) leaveFullscreen();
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
        cursor.removeCallbacks(hideCursor);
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
