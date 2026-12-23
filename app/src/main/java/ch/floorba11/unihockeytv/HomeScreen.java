package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Oberflaeche im Stil eines TV-Streamingdiensts: oben Reiter, dahinter das Bild des gewaehlten
 * Videos, unten Reihen. Die Fernbedienung wird hier ganz selbst ausgewertet.
 */
final class HomeScreen extends FrameLayout {
    private static final String START = "Start", LEAGUES = "Ligen", FAVORITES = "Favoriten", SEARCH = "Suche", MORE = "Mehr";
    private static final String[] TABS = {START, LEAGUES, FAVORITES, SEARCH, MORE};
    private static final String[] KEYS = {"ABCDEFGHIJKLM", "NOPQRSTUVWXYZ", "ÄÖÜ0123456789"};
    private static final int HERO = 262, ROW_ITEMS = 24, CLUBS_PER_ROW = 7;

    private final Activity activity;
    private final Ui ui;
    private final Library library;
    private final Consumer<Item> play;
    private final LinearLayout tabs, content;
    private final ScrollView scroll;
    private final ImageView backdrop;
    private final TextView heroBadge, heroTitle, heroInfo, heroHint;
    private final LinearLayout heroLogos;
    private final List<Row> rows = new ArrayList<>();
    private final List<View> moreTiles = new ArrayList<>();
    private final Runnable loadBackdrop = this::loadBackdrop;
    private String tab = START, league, query = "", status = "Videos werden geladen …";
    private Item hero;

    HomeScreen(Activity a, Library library, Consumer<Item> play) {
        super(a);
        activity = a;
        this.library = library;
        this.play = play;
        ui = new Ui(a);
        setBackgroundColor(Ui.BACKGROUND);

        backdrop = new ImageView(a);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(backdrop, new LayoutParams(ui.dp(640), ui.dp(360), Gravity.TOP | Gravity.END));
        addView(shade(GradientDrawable.Orientation.LEFT_RIGHT), new LayoutParams(ui.dp(640), ui.dp(361), Gravity.TOP | Gravity.END));
        addView(shade(GradientDrawable.Orientation.BOTTOM_TOP), new LayoutParams(Ui.FILL, ui.dp(361)));

        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setGravity(Gravity.BOTTOM);
        text.setPadding(ui.dp(Row.SIDE), 0, 0, ui.dp(10));
        heroBadge = ui.text("", 10, Color.WHITE, true);
        heroBadge.setPadding(ui.dp(7), ui.dp(3), ui.dp(7), ui.dp(3));
        heroBadge.setLetterSpacing(0.06f);
        text.addView(heroBadge, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        heroLogos = new LinearLayout(a);
        heroLogos.setPadding(0, ui.dp(8), 0, 0);
        text.addView(heroLogos);
        heroTitle = ui.text("", 27, Color.WHITE, true);
        heroTitle.setSingleLine(false);
        heroTitle.setMaxLines(2);
        heroTitle.setPadding(0, ui.dp(6), 0, 0);
        text.addView(heroTitle, new LinearLayout.LayoutParams(ui.dp(520), Ui.WRAP));
        heroInfo = ui.text("", 14, Color.argb(215, 255, 255, 255), false);
        heroInfo.setPadding(0, ui.dp(4), 0, 0);
        text.addView(heroInfo);
        heroHint = ui.text("", 12, Ui.GREY, false);
        heroHint.setPadding(0, ui.dp(4), 0, 0);
        text.addView(heroHint);
        addView(text, new LayoutParams(Ui.FILL, ui.dp(HERO)));

        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setPadding(0, 0, 0, ui.dp(200));
        scroll = new ScrollView(a) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; } // wir scrollen selbst
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.addView(content);
        LayoutParams sp = new LayoutParams(Ui.FILL, Ui.FILL);
        sp.topMargin = ui.dp(HERO);
        addView(scroll, sp);

        tabs = new LinearLayout(a);
        tabs.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        tabs.setBackground(ui.shape(Color.argb(120, 40, 42, 50), 30));
        for (String name : TABS) {
            TextView t = ui.pill(name, false);
            t.setOnClickListener(v -> down(v));
            tabs.addView(t);
        }
        LayoutParams tp = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.topMargin = ui.dp(16);
        addView(tabs, tp);
        build();
        tabs.getChildAt(0).requestFocus();
    }

    /** Webseiten, WLAN usw. fuer den Reiter «Mehr». */
    void setMoreTiles(Map<String, Runnable> tiles) {
        moreTiles.clear();
        tiles.forEach((name, action) -> {
            TextView t = ui.pill(name, false);
            t.setOnClickListener(v -> action.run());
            moreTiles.add(t);
        });
        if (tab.equals(MORE)) refresh();
    }

    void setStatus(String s) {
        status = s;
        if (rows.isEmpty() || hero == null) showPageHero();
    }

    /** Neu aufbauen und den Fokus moeglichst behalten. */
    void refresh() {
        int row = focusedRow();
        int index = row < 0 ? -1 : rows.get(row).focusedIndex();
        String title = row < 0 ? "" : rows.get(row).title;
        Object key = row < 0 ? null : rows.get(row).at(index).getTag();
        build();
        if (row < 0) return;
        for (Row r : rows) {
            if (!r.title.equals(title) || key == null) continue;
            for (int i = 0; i < r.count(); i++) {
                if (key.equals(r.at(i).getTag())) { focusRow(rows.indexOf(r), i); return; }
            }
        }
        if (rows.isEmpty()) tabView().requestFocus();
        else focusRow(Math.min(row, rows.size() - 1), index);
    }

    /** Zurueck: zuerst zu den Reitern, dann auf Start. true = verarbeitet. */
    boolean back() {
        if (focusedRow() >= 0) {
            tabView().requestFocus();
            scroll.smoothScrollTo(0, 0);
            return true;
        }
        if (tab.equals(START)) return false;
        select(START);
        tabView().requestFocus();
        return true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code < KeyEvent.KEYCODE_DPAD_UP || code > KeyEvent.KEYCODE_DPAD_RIGHT) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) move(code);
        return true;
    }

    private void move(int code) {
        int row = focusedRow();
        View focused = findFocus();
        if (row < 0) { // Reiter
            int i = Math.max(0, tabs.indexOfChild(tabs.getFocusedChild()));
            if (tabs.getFocusedChild() == null) tabView().requestFocus();
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN) down(focused);
            else if (code == KeyEvent.KEYCODE_DPAD_LEFT && i > 0) selectAt(i - 1);
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT && i < TABS.length - 1) selectAt(i + 1);
            return;
        }
        Row r = rows.get(row);
        int i = r.focusedIndex();
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:  if (i > 0) r.focus(i - 1); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (i < r.count() - 1) r.focus(i + 1); break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (row == 0) tabView().requestFocus();
                else { rows.get(row - 1).focusFrom(Row.center(focused)); scrollTo(row - 1); }
                break;
            default:
                if (row < rows.size() - 1) { rows.get(row + 1).focusFrom(Row.center(focused)); scrollTo(row + 1); }
        }
        if (focusedRow() < 0 || hero == null) showPageHero();
    }

    private void down(View from) {
        if (rows.isEmpty()) return;
        rows.get(0).focusFrom(Row.center(from));
        scrollTo(0);
    }

    private void focusRow(int row, int index) {
        rows.get(row).focus(index);
        scrollTo(row);
    }

    private void scrollTo(int row) {
        View r = rows.get(row);
        if (r.isLaidOut()) scroll.smoothScrollTo(0, r.getTop());
        else post(() -> scroll.scrollTo(0, r.getTop()));
    }

    private int focusedRow() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).focusedIndex() >= 0) return i;
        return -1;
    }

    private void selectAt(int i) {
        select(TABS[i]);
        tabs.getChildAt(i).requestFocus();
    }

    private void select(String name) {
        tab = name;
        build();
        scroll.scrollTo(0, 0);
    }

    private View tabView() {
        for (int i = 0; i < TABS.length; i++) if (TABS[i].equals(tab)) return tabs.getChildAt(i);
        return tabs.getChildAt(0);
    }

    // ---- Seiten ----

    private void build() {
        for (int i = 0; i < TABS.length; i++) {
            TextView t = (TextView) tabs.getChildAt(i);
            t.setSelected(TABS[i].equals(tab));
            ui.stylePill(t, t.isFocused(), t.isSelected());
        }
        rows.clear();
        content.removeAllViews();
        hero = null;
        switch (tab) {
            case START:
                addVideos("Live und demnächst", library.streams(Item::isTop));
                if (library.hasFavorites()) {
                    addVideos("Highlights deiner Favoriten", library.videos(Item.HIGHLIGHT, i -> i.isTop() && library.isFavorite(i)));
                }
                addVideos("Highlights", library.videos(Item.HIGHLIGHT, Item::isTop));
                addVideos("Wiederholungen", library.videos(Item.REPLAY, Item::isTop));
                break;
            case LEAGUES:
                buildLeagues();
                break;
            case FAVORITES:
                addAll(i -> i.isTop() && library.isFavorite(i));
                buildClubs();
                break;
            case SEARCH:
                buildKeyboard();
                if (query.trim().length() > 0) addAll(Library.search(query));
                break;
            default:
                Row more = row("Webseiten und Einstellungen", false);
                for (View v : moreTiles) {
                    if (v.getParent() != null) ((LinearLayout) v.getParent()).removeView(v);
                    more.add(v);
                }
        }
        showPageHero();
    }

    private void buildLeagues() {
        List<String> all = library.leagues();
        if (all.isEmpty()) return;
        if (league == null || !all.contains(league)) league = all.get(0);
        Row names = row("", false);
        for (String name : all) {
            TextView t = ui.pill((library.isFavorite(name) ? "★ " : "") + name, name.equals(league));
            t.setTag(name);
            t.setOnClickListener(v -> { league = name; refresh(); });
            t.setOnLongClickListener(v -> { library.toggleFavorite(name); refresh(); return true; });
            names.add(t);
        }
        addAll(i -> i.league.equals(league));
    }

    private void buildClubs() {
        Row row = null;
        for (Map.Entry<String, String> club : library.clubs().entrySet()) {
            if (row == null || row.count() == CLUBS_PER_ROW) {
                row = row(row == null ? "Teams auswählen" : "", true);
            }
            String name = club.getKey();
            View v = ui.club(name, club.getValue(), library.isFavorite(name));
            v.setTag("verein " + name);
            v.setOnClickListener(x -> { library.toggleFavorite(name); refreshAtClub(name); });
            row.add(v);
        }
    }

    /** Beim Umschalten aendert sich die Reihenfolge; der Fokus bleibt auf dem Verein. */
    private void refreshAtClub(String name) {
        build();
        for (Row r : rows) {
            for (int i = 0; i < r.count(); i++) {
                if (("verein " + name).equals(r.at(i).getTag())) { focusRow(rows.indexOf(r), i); showPageHero(); return; }
            }
        }
    }

    private void buildKeyboard() {
        for (String line : KEYS) {
            Row r = row("", true);
            for (char ch : line.toCharArray()) addKey(r, String.valueOf(ch), 40, () -> query += ch);
            if (line == KEYS[0]) addKey(r, "⌫", 60, () -> query = query.isEmpty() ? "" : query.substring(0, query.length() - 1));
            if (line == KEYS[1]) addKey(r, "Leer", 60, () -> query += " ");
            if (line == KEYS[2]) addKey(r, "Neu", 60, () -> query = "");
        }
    }

    private void addKey(Row r, String label, int width, Runnable change) {
        View v = ui.key(label, width);
        v.setTag("taste " + label);
        v.setOnClickListener(x -> {
            change.run();
            int row = focusedRow(), index = rows.get(row).focusedIndex();
            build();
            rows.get(row).focus(index); // ohne Scrollen: Tastatur und Treffer bleiben sichtbar
            showPageHero();
        });
        r.add(v);
    }

    private void addAll(Predicate<Item> filter) {
        addVideos("Live und demnächst", library.streams(filter));
        addVideos("Highlights", library.videos(Item.HIGHLIGHT, filter));
        addVideos("Wiederholungen", library.videos(Item.REPLAY, filter));
    }

    private void addVideos(String title, List<Item> items) {
        if (items.isEmpty()) return;
        Row r = row(title, false);
        for (Item i : items.subList(0, Math.min(ROW_ITEMS, items.size()))) {
            View card = ui.card(i, library.isFavorite(i));
            card.setTag(i.key());
            View.OnFocusChangeListener look = card.getOnFocusChangeListener();
            card.setOnFocusChangeListener((v, on) -> { look.onFocusChange(v, on); if (on) showHero(i); });
            card.setOnClickListener(v -> {
                if (i.isUpcoming() || !i.hasStream()) menu(i);
                else if (i.isBreak()) askBreak(i);
                else play.accept(i);
            });
            card.setOnLongClickListener(v -> { menu(i); return true; });
            r.add(card);
        }
    }

    private Row row(String title, boolean grid) {
        Row r = new Row(activity, ui, title, grid);
        rows.add(r);
        content.addView(r);
        return r;
    }

    private void askBreak(Item i) {
        new AlertDialog.Builder(activity)
                .setTitle(i.title() + "  " + i.score())
                .setMessage("Dieses Spiel hat gerade Pause.")
                .setPositiveButton("Anderes Spiel wählen", null)
                .setNegativeButton("Trotzdem schauen", (d, w) -> play.accept(i))
                .show();
    }

    private void menu(Item i) {
        String[] names = {i.home, i.away, i.league};
        String[] labels = new String[names.length];
        for (int n = 0; n < names.length; n++) {
            labels[n] = library.isFavorite(names[n]) ? "★  " + names[n] + " nicht mehr merken" : "☆  " + names[n] + " merken";
        }
        new AlertDialog.Builder(activity)
                .setTitle(i.isUpcoming() ? i.title() + ": " + i.date() : i.title())
                .setItems(labels, (d, n) -> { library.toggleFavorite(names[n]); refresh(); })
                .setNegativeButton("Schliessen", null)
                .show();
    }

    // ---- Kopfbereich ----

    private void showHero(Item i) {
        hero = i;
        heroBadge.setVisibility(VISIBLE);
        ui.setBadge(heroBadge, i);
        heroLogos.removeAllViews();
        for (String url : new String[]{i.homeLogo, i.awayLogo}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(38), ui.dp(38));
            p.rightMargin = ui.dp(10);
            heroLogos.addView(ui.logo(url, 38), p);
        }
        heroTitle.setText(i.title());
        heroInfo.setText(i.league + "  ·  " + i.date() + (i.score().isEmpty() ? "" : "  ·  " + i.score()));
        heroHint.setText(i.isUpcoming() || !i.hasStream() ? "OK: Team oder Liga merken" : "OK: abspielen    OK halten: Team oder Liga merken");
        removeCallbacks(loadBackdrop);
        postDelayed(loadBackdrop, 250); // beim schnellen Blaettern nicht jedes Bild laden
    }

    private void loadBackdrop() {
        backdrop.setImageDrawable(null);
        if (hero == null) return;
        backdrop.setAlpha(0f);
        Images.into(backdrop, hero.image, ui.dp(640));
        backdrop.animate().alpha(1f).setDuration(400).start();
    }

    /** Kopfbereich, solange kein Video gewaehlt ist. */
    private void showPageHero() {
        if (focusedRow() >= 0 && hero != null) return;
        List<Item> best = Library.concat(library.streams(i -> i.isTop() && i.isLive()), library.videos(Item.HIGHLIGHT, Item::isTop));
        if (tab.equals(START) && !best.isEmpty()) {
            showHero(best.get(0));
            heroHint.setText("▼ Videos auswählen");
            return;
        }
        hero = null;
        removeCallbacks(loadBackdrop);
        backdrop.setImageDrawable(null);
        heroBadge.setVisibility(GONE);
        heroLogos.removeAllViews();
        heroHint.setText("");
        switch (tab) {
            case START:
                heroTitle.setText("Unihockey TV");
                heroInfo.setText(status);
                break;
            case LEAGUES:
                heroTitle.setText(league == null ? "Ligen" : league);
                heroInfo.setText(library.isEmpty() ? status : "Liga wählen und mit OK öffnen");
                heroHint.setText(library.isEmpty() ? "" : "OK halten: Liga merken");
                break;
            case FAVORITES:
                heroTitle.setText("Favoriten");
                heroInfo.setText(library.isEmpty() ? status : "Teams unten mit OK auswählen. Ihre Videos erscheinen hier und auf Start.");
                break;
            case SEARCH:
                heroTitle.setText(query.isEmpty() ? "Suche" : query + "|");
                int hits = query.trim().isEmpty() ? 0 : library.streams(Library.search(query)).size()
                        + library.videos(Item.HIGHLIGHT, Library.search(query)).size()
                        + library.videos(Item.REPLAY, Library.search(query)).size();
                heroInfo.setText(query.trim().isEmpty() ? "Team oder Liga eingeben" : hits == 1 ? "1 Treffer" : hits + " Treffer");
                break;
            default:
                heroTitle.setText("Mehr");
                heroInfo.setText("Die Webseiten bedienst du mit einem Mauszeiger.");
        }
    }

    private View shade(GradientDrawable.Orientation o) {
        View v = new View(activity);
        int clear = Ui.BACKGROUND & 0x00FFFFFF;
        v.setBackground(new GradientDrawable(o, new int[]{Ui.BACKGROUND, clear | 0x66000000, clear | 0x22000000}));
        return v;
    }
}
