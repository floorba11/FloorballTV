package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Zeigt ein Video im Vollbild oder zwei nebeneinander, dazu die Leiste zum Umschalten auf andere Spiele. */
public class VideoActivity extends Activity implements Pane.Host {
    private static final int OSD_MS = 3500, BAR_MS = 30_000, SCORES_MS = 10_000;
    private static final String HELP = "OK: Pause      ◀ ▶: 10 Sekunden      ▼: andere Spiele      Zurück: Übersicht",
            HELP_SPLIT = "◀ ▶: Ton wechseln      OK: dieses Spiel gross      ▼: andere Spiele";

    private final List<Pane> panes = new ArrayList<>();
    private Ui ui;
    private FrameLayout root, stage;
    private LinearLayout osd;
    private TextView osdTitle, osdText;
    private ProgressBar bar;
    private GameBar games;
    private LiveScores scores;
    private int selected;
    private boolean detailsShown, handedOver;
    private final Runnable hideOsd = this::hideOsd, tick = this::tick, closeGames = this::closeGames, refreshScores = this::refreshScores;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui = new Ui(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        stage = new FrameLayout(this);
        root.addView(stage, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));

        osd = new LinearLayout(this);
        osd.setOrientation(LinearLayout.VERTICAL);
        osd.setPadding(ui.dp(48), ui.dp(24), ui.dp(48), ui.dp(28));
        osd.setBackgroundColor(Color.argb(170, 0, 0, 0));
        osdTitle = ui.text("", 20, Color.WHITE, true);
        osdText = ui.text("", 14, Color.argb(215, 255, 255, 255), false);
        osdText.setPadding(0, ui.dp(4), 0, ui.dp(8));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        osd.addView(osdTitle);
        osd.addView(osdText);
        osd.addView(bar, new LinearLayout.LayoutParams(Ui.FILL, ui.dp(6)));
        root.addView(osd, new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.BOTTOM));

        Library library = Library.get(this);
        games = new GameBar(this, library, this::switchTo, this::addBeside);
        games.close();
        root.addView(games, new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.BOTTOM));
        setContentView(root);
        scores = new LiveScores(this, root, library, () -> { if (games.isOpen()) showGames(); });
        scores.setBundesliga(Bundesliga.stored(this));
        add(getIntent().getExtras() == null ? new Bundle() : getIntent().getExtras());
    }

    // ---- Fenster ----

    private Pane pane() { return panes.get(selected); }

    private boolean isSplit() { return panes.size() > 1; }

    private void add(Bundle clip) {
        Pane p = Pane.create(this, clip, this);
        panes.add(p);
        stage.addView(p);
        arrange();
        p.start();
    }

    private void remove(Pane p) {
        int i = panes.indexOf(p);
        if (i < 0) return;
        p.release();
        stage.removeView(p);
        panes.remove(i);
        selected = 0;
    }

    /** Groesse, Rahmen und Ton: Es ist immer nur das gewaehlte Video zu hoeren. */
    private void arrange() {
        for (int i = 0; i < panes.size(); i++) {
            Pane p = panes.get(i);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL);
            if (isSplit()) {
                int width = root.getWidth() / 2 - ui.dp(12);
                lp = new FrameLayout.LayoutParams(width, width * 9 / 16, Gravity.CENTER_VERTICAL | (i == 0 ? Gravity.START : Gravity.END));
                lp.setMargins(ui.dp(6), 0, ui.dp(6), 0);
            }
            p.setLayoutParams(lp);
            p.setSmall(isSplit());
            p.setSound(i == selected);
            p.setForeground(isSplit() && i == selected ? ui.stroke(2) : null);
        }
        showOsd("Video wird geladen …", Long.MAX_VALUE);
    }

    private void select(int i) {
        if (i < 0 || i >= panes.size()) return;
        selected = i;
        arrange();
        showOsd(HELP_SPLIT, 5000);
    }

    /** Das gewaehlte Video gross zeigen, das andere schliessen. */
    private void enlarge() {
        remove(panes.get(1 - selected));
        arrange();
        if (pane().isReady()) showOsd(HELP, 5000);
    }

    private void switchTo(Item i) {
        closeGames();
        int at = selected;
        Pane old = pane();
        remove(old);
        if (panes.isEmpty()) {
            add(i.clip());
        } else { // im gewaehlten Fenster ersetzen
            Pane fresh = Pane.create(this, i.clip(), this);
            panes.add(at, fresh);
            stage.addView(fresh);
            selected = at;
            arrange();
            fresh.start();
        }
    }

    private void addBeside(Item i) {
        closeGames();
        selected = 0;
        add(i.clip());
    }

    // ---- Bedienung vom Handy (Remote) ----

    void fromPhone(Item i, boolean beside) {
        for (Pane p : panes) if (p.text("key").equals(i.key())) return; // laeuft schon
        if (beside && !isSplit()) addBeside(i);
        else switchTo(i);
    }

    void fromPhone(String command) {
        closeGames();
        switch (command) {
            case "pause": togglePause(); break;
            case "zurueck": seek(-10); break;
            case "vor": seek(10); break;
            case "ton": if (isSplit()) select(1 - selected); break;
            case "gross": if (isSplit()) enlarge(); break;
            default:
        }
    }

    void describe(JSONObject o) throws JSONException {
        JSONArray titles = new JSONArray();
        for (Pane p : panes) titles.put(p.text("title"));
        o.put("titel", titles).put("ton", selected).put("laeuft", pane().isPlaying()).put("live", pane().isLive());
    }

    // ---- Meldungen der Videos ----

    @Override
    public void started(Pane p) {
        if (isSplit()) showOsd(HELP_SPLIT, 6000);
        else showOsd(HELP, 5000);
    }

    @Override
    public void ended(Pane p) {
        if (!isSplit()) {
            finish();
            return;
        }
        remove(p);
        arrange();
        showOsd(HELP, 5000);
    }

    @Override
    public void failed(Pane p, Intent page, String message) {
        if (isFinishing() || handedOver || !panes.contains(p)) return;
        if (page == null || isSplit()) {
            p.showNote(message);
            showOsd(message, isSplit() ? 6000 : Long.MAX_VALUE);
            return;
        }
        handedOver = true;
        startActivity(page);
        finish();
    }

    @Override
    public void message(Pane p, String text) { if (p == pane()) showOsd(text, Long.MAX_VALUE); }

    // ---- Leiste mit den anderen Spielen ----

    private void showGames() {
        List<String> shown = new ArrayList<>();
        for (Pane p : panes) shown.add(p.text("key"));
        hideOsd();
        games.show(shown, isSplit());
    }

    private void openGames() {
        showGames();
        root.postDelayed(closeGames, BAR_MS);
        refreshScores();
    }

    private void closeGames() {
        root.removeCallbacks(closeGames);
        root.removeCallbacks(refreshScores);
        scores.stop();
        games.close();
    }

    /** Resultate nur holen, solange die Leiste offen ist: Die verdeckte Webseite braucht viel Speicher. */
    private void refreshScores() { scores.start(() -> root.postDelayed(refreshScores, SCORES_MS)); }

    // ---- Fernbedienung ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        if (code == KeyEvent.KEYCODE_BACK && (games.isOpen() || isSplit())) {
            if (down && e.getRepeatCount() == 0) {
                if (games.isOpen()) closeGames();
                else enlarge();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_BACK || e.isSystem() && !KeyEvent.isMediaSessionKey(code)) return super.dispatchKeyEvent(e);
        if (games.isOpen()) {
            root.removeCallbacks(closeGames);
            root.postDelayed(closeGames, BAR_MS);
            if (ok) return super.dispatchKeyEvent(e); // die Karte wertet auch langes Druecken aus
            if (down && code == KeyEvent.KEYCODE_DPAD_DOWN && e.getRepeatCount() == 0) closeGames();
            else if (down && (code != KeyEvent.KEYCODE_DPAD_UP || e.getRepeatCount() == 0)) games.key(code);
            return true;
        }
        if (!down) return true;
        boolean first = e.getRepeatCount() == 0;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (first) openGames();
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (first) detailsOrPage();
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (!first) break;
                if (isSplit()) enlarge();
                else togglePause();
                break;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (first) togglePause();
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (isSplit()) select(0);
                else seek(e.getRepeatCount() > 5 ? -60 : -10);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (isSplit()) select(1);
                else seek(e.getRepeatCount() > 5 ? 60 : 10);
                break;
            default:
        }
        return true;
    }

    /** Einmal hoch: technische Angaben, gleich nochmals: die Webseite des Spiels. */
    private void detailsOrPage() {
        if (!isSplit() && detailsShown && osd.getVisibility() == View.VISIBLE) {
            startActivity(new Intent(this, WebActivity.class).putExtra("url", pane().text("url")));
            finish();
            return;
        }
        StringBuilder all = new StringBuilder();
        for (Pane p : panes) all.append(all.length() > 0 ? "   |   " : "").append(p.details());
        showOsd(all + (isSplit() ? "" : "      ▲ nochmals: Webseite"), 8000);
        detailsShown = true;
    }

    private void togglePause() {
        if (!pane().isReady()) return;
        boolean on = !pane().isPlaying();
        for (Pane p : panes) p.setPlaying(on);
        showOsd(null, on ? OSD_MS : Long.MAX_VALUE);
    }

    private void seek(int seconds) {
        if (pane().seek(seconds)) showOsd(null, pane().isPlaying() ? OSD_MS : Long.MAX_VALUE);
    }

    /** Leiste unten; ohne Text stehen Zustand und Zeit darin. */
    private void showOsd(String text, long ms) {
        detailsShown = false;
        StringBuilder title = new StringBuilder();
        for (int i = 0; i < panes.size(); i++) {
            title.append(i > 0 ? "      " : "").append(isSplit() && i == selected ? "🔊 " : "").append(panes.get(i).text("title"));
        }
        osdTitle.setText(title);
        osd.setTag(text);
        osd.setVisibility(games.isOpen() ? View.GONE : View.VISIBLE);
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
        if (panes.isEmpty()) return;
        Pane p = pane();
        long at = p.position(), end = p.duration();
        boolean known = end > 0 && !isSplit();
        bar.setVisibility(known ? View.VISIBLE : View.INVISIBLE);
        if (known) bar.setProgress((int) (1000 * at / end));
        String state = !p.isPlaying() ? "Pause" : p.isLive() ? "Live" : "Läuft";
        osdText.setText(osd.getTag() != null ? (String) osd.getTag() : known ? state + "   " + clock(at) + " / " + clock(end) : state);
        osd.postDelayed(tick, 500);
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.GERMAN, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.GERMAN, "%d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onPause() {
        for (Pane p : panes) p.setPlaying(false);
        closeGames();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        closeGames();
        osd.removeCallbacks(tick);
        osd.removeCallbacks(hideOsd);
        while (!panes.isEmpty()) remove(panes.get(0));
        super.onDestroy();
    }
}
