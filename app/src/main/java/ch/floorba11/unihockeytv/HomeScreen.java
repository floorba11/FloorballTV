package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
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
    private static final String START = "Start", PROGRAMME = "Programm", WORLD = "IFF", GERMANY = "Bundesliga", LEAGUES = "Ligen", FAVORITES = "Favoriten", SEARCH = "Suche", MORE = "Mehr";
    private static final String[] TABS = {START, PROGRAMME, LEAGUES, WORLD, GERMANY, FAVORITES, SEARCH, MORE};
    private static final String[] KEYS = {"ABCDEFGHIJKLM", "NOPQRSTUVWXYZ", "ÄÖÜ0123456789"};
    private static final int HERO = 262, ROW_ITEMS = 24, CLUBS_PER_ROW = 7, SLIDES = 6, DAYS = 7;
    private static final long SLIDE_MS = 8000;

    private final Activity activity;
    private final Ui ui;
    private final Library library;
    private final Consumer<Item> play;
    private final LinearLayout tabs, content;
    private final ScrollView scroll;
    private final ImageView backdrop;
    private final TextView heroBadge, heroTitle, heroInfo, heroHint;
    private final LinearLayout heroLogos, heroMarks, heroTeams, dots;
    private final FrameLayout stage;
    private final List<Row> rows = new ArrayList<>();
    private final List<View> moreTiles = new ArrayList<>();
    private final Runnable loadBackdrop = this::loadBackdrop, nextSlide = this::nextSlide;
    private final Runnable phone;
    private int slide;
    private String tab = START, league, team, query = "", status = "Videos werden geladen …";
    private Item hero;

    HomeScreen(Activity a, Library library, Runnable phone, Consumer<Item> play) {
        super(a);
        this.phone = phone;
        activity = a;
        this.library = library;
        this.play = play;
        ui = new Ui(a);
        setBackgroundColor(Ui.BACKGROUND);

        backdrop = new ImageView(a);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        heroTeams = new LinearLayout(a); // statt des Fotos: Teamfarben mit grossen Logos
        heroTeams.setGravity(Gravity.CENTER);
        heroTeams.setPadding(ui.dp(150), ui.dp(20), 0, ui.dp(70));
        stage = new FrameLayout(a);
        stage.addView(backdrop, new LayoutParams(Ui.FILL, Ui.FILL));
        addView(stage, new LayoutParams(ui.dp(640), ui.dp(360), Gravity.TOP | Gravity.END));
        addView(shade(GradientDrawable.Orientation.LEFT_RIGHT), new LayoutParams(ui.dp(640), ui.dp(361), Gravity.TOP | Gravity.END));
        addView(shade(GradientDrawable.Orientation.BOTTOM_TOP), new LayoutParams(Ui.FILL, ui.dp(361)));
        addView(heroTeams, new LayoutParams(ui.dp(640), ui.dp(360), Gravity.TOP | Gravity.END)); // vor der Abdunklung

        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setGravity(Gravity.BOTTOM);
        text.setPadding(ui.dp(Row.SIDE), 0, 0, ui.dp(10));
        LinearLayout badges = new LinearLayout(a);
        text.addView(badges);
        heroBadge = ui.text("", 10, Color.WHITE, true);
        heroBadge.setPadding(ui.dp(7), ui.dp(3), ui.dp(7), ui.dp(3));
        heroBadge.setLetterSpacing(0.06f);
        badges.addView(heroBadge, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        heroMarks = new LinearLayout(a);
        badges.addView(heroMarks);
        heroLogos = new LinearLayout(a);
        heroLogos.setPadding(0, ui.dp(8), 0, 0);
        text.addView(heroLogos);
        heroTitle = ui.text("", 27, Color.WHITE, true);
        heroTitle.setSingleLine(false);
        heroTitle.setMaxLines(2);
        heroTitle.setPadding(0, ui.dp(6), 0, 0);
        text.addView(heroTitle, new LinearLayout.LayoutParams(ui.dp(450), Ui.WRAP));
        heroInfo = ui.text("", 14, Color.argb(215, 255, 255, 255), false);
        heroInfo.setSingleLine(false);
        heroInfo.setPadding(0, ui.dp(4), 0, 0);
        text.addView(heroInfo);
        heroHint = ui.text("", 12, Ui.GREY, false);
        heroHint.setPadding(0, ui.dp(4), 0, 0);
        text.addView(heroHint);
        dots = new LinearLayout(a);
        LayoutParams dp = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.END);
        dp.setMargins(0, ui.dp(HERO - 22), ui.dp(Row.SIDE), 0);
        addView(dots, dp);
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
        tp.leftMargin = ui.dp(36); // links steht der Name, rechts nur die Uhr
        addView(tabs, tp);
        SpannableString name = new SpannableString("UNIHOCKEY TV");
        name.setSpan(new ForegroundColorSpan(Ui.RED), 10, 12, 0);
        TextView brand = ui.text("", 13, Color.WHITE, true);
        brand.setText(name);
        brand.setLetterSpacing(0.08f);
        LayoutParams bp = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.START);
        bp.setMargins(ui.dp(Row.SIDE), ui.dp(30), 0, 0);
        addView(brand, bp);
        TextClock clock = new TextClock(a);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(16);
        clock.setTextColor(Color.WHITE);
        LayoutParams cp = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.END);
        cp.setMargins(0, ui.dp(28), ui.dp(Row.SIDE), 0);
        addView(clock, cp);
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
        if (team != null) {
            closeTeam();
            return true;
        }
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
        team = null;
        slide = 0;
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
        if (team != null) {
            buildTeam();
            showPageHero();
            return;
        }
        switch (tab) {
            case START:
                addVideos("Live und demnächst", library.streams(i -> i.isTop() || i.iff && i.isLive()), true);
                if (library.hasFavorites()) {
                    addVideos("Highlights deiner Favoriten", library.videos(Item.HIGHLIGHT, i -> (i.isTop() || i.iff) && library.isFavorite(i)));
                }
                addVideos("Highlights", library.videos(Item.HIGHLIGHT, Item::isTop));
                addVideos("International (IFF)", Library.concat(library.streams(i -> i.iff && !i.isLive()),
                        library.videos(Item.HIGHLIGHT, i -> i.iff)));
                addVideos("Wiederholungen", library.videos(Item.REPLAY, Item::isTop));
                break;
            case PROGRAMME:
                library.programme(DAYS).forEach(this::addVideos);
                break;
            case GERMANY:
                addVideos("Live und demnächst", library.streams(i -> i.german), true);
                addVideos("Aufzeichnungen", library.videos(Item.REPLAY, i -> i.german));
                buildClubs("Teams", i -> i.german && i.league.startsWith("Bundesliga"), this::openTeam);
                break;
            case WORLD:
                addVideos("Live und demnächst", library.streams(i -> i.iff), true);
                for (String name : library.tournaments()) {
                    addVideos(name + ": Highlights", library.videos(Item.HIGHLIGHT, i -> i.iff && i.league.equals(name)));
                    addVideos(name + ": Ganze Spiele", library.videos(Item.REPLAY, i -> i.iff && i.league.equals(name)));
                }
                break;
            case LEAGUES:
                buildLeagues();
                break;
            case FAVORITES:
                addAll(i -> (i.isTop() || i.iff || i.german) && library.isFavorite(i));
                buildClubs("Teams auswählen", Item::isTop, this::toggleClub);
                buildClubs("Teams der Bundesliga auswählen", i -> i.german && i.league.startsWith("Bundesliga"), this::toggleClub);
                buildClubs("Internationale Teams auswählen", i -> i.iff, this::toggleClub);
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
        buildClubs("Teams", i -> i.league.equals(league), this::openTeam);
    }

    // ---- Teamseite ----

    /** Naechste Spiele, Resultate und Videos eines Teams. */
    void openTeam(String name) {
        team = name;
        scroll.scrollTo(0, 0);
        build();
        focusRow(0, 0);
        showPageHero();
    }

    private void closeTeam() {
        team = null;
        build();
        scroll.scrollTo(0, 0);
        tabView().requestFocus();
        showPageHero();
    }

    private void buildTeam() {
        String name = team;
        TextView star = ui.pill(library.isFavorite(name) ? "★  Nicht mehr merken" : "☆  Team merken", false);
        star.setTag("merken");
        star.setOnClickListener(v -> { library.toggleFavorite(name); refresh(); });
        TextView close = ui.pill("Zurück", false);
        close.setOnClickListener(v -> closeTeam());
        row("", false).add(star).add(close);
        Predicate<Item> games = library.team(name);
        addVideos("Nächste Spiele", library.streams(games));
        addVideos("Resultate und Highlights", library.videos(Item.HIGHLIGHT, games));
        addVideos("Ganze Spiele", library.videos(Item.REPLAY, games));
    }

    private void buildClubs(String title, Predicate<Item> filter, Consumer<String> open) {
        Row row = null;
        for (Map.Entry<String, String> club : library.clubs(filter).entrySet()) {
            if (row == null || row.count() == CLUBS_PER_ROW) {
                row = row(row == null ? title : "", true);
            }
            String name = club.getKey();
            View v = ui.club(name, club.getValue(), library.isFavorite(name));
            v.setTag("verein " + name);
            v.setOnClickListener(x -> open.accept(name));
            v.setOnLongClickListener(x -> { openTeam(name); return true; });
            row.add(v);
        }
    }

    /** Beim Umschalten aendert sich die Reihenfolge; der Fokus bleibt auf dem Verein. */
    private void toggleClub(String name) {
        library.toggleFavorite(name);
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
            if (line == KEYS[2]) {
                addKey(r, "Neu", 60, () -> query = "");
                View v = ui.key("Mit dem Handy suchen", 170);
                v.setTag("taste Handy");
                v.setOnClickListener(x -> phone.run());
                r.add(v);
            }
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

    private void addVideos(String title, List<Item> items) { addVideos(title, items, false); }

    private void addVideos(String title, List<Item> items, boolean large) {
        if (items.isEmpty()) return;
        Row r = row(title, false);
        for (Item i : items.subList(0, Math.min(ROW_ITEMS, items.size()))) {
            View card = ui.card(i, library.isFavorite(i), large);
            card.setTag(i.key());
            View.OnFocusChangeListener look = card.getOnFocusChangeListener();
            card.setOnFocusChangeListener((v, on) -> { look.onFocusChange(v, on); if (on) { removeCallbacks(nextSlide); showDots(0, 0); showHero(i); } });
            card.setOnClickListener(v -> {
                if (i.isUpcoming() || !i.hasStream()) menu(i);
                else if (i.mayNeedPass() && i.pass().equals(Item.NEEDED)) askPass(i);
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

    private void askPass(Item i) {
        new AlertDialog.Builder(activity)
                .setTitle(i.title())
                .setMessage("Für dieses Spiel brauchst du einen Pass der IFF. Am einfachsten kaufst du ihn auf dem Handy "
                        + "in der IFF-App oder auf app.floorball.sport, mit derselben Telefonnummer wie hier.")
                .setPositiveButton("OK", null)
                .setNegativeButton("Schon gekauft: abspielen", (d, w) -> {
                    library.forgetPass(i);
                    play.accept(i);
                })
                .show();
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
        String[] names = {i.home, i.away, i.home, i.away, i.league};
        String[] labels = new String[names.length];
        for (int n = 0; n < names.length; n++) {
            labels[n] = n < 2 ? "▶  Teamseite " + names[n] : library.isFavorite(names[n]) ? "★  " + names[n] + " nicht mehr merken" : "☆  " + names[n] + " merken";
        }
        new AlertDialog.Builder(activity)
                .setTitle(i.isUpcoming() ? i.title() + ": " + i.date() : i.title())
                .setItems(labels, (d, n) -> {
                    if (n < 2) { openTeam(names[n]); return; }
                    library.toggleFavorite(names[n]);
                    refresh();
                })
                .setNegativeButton("Schliessen", null)
                .show();
    }

    // ---- Kopfbereich ----

    private void showHero(Item i) {
        hero = i;
        heroBadge.setVisibility(VISIBLE);
        ui.setBadge(heroBadge, i);
        heroMarks.removeAllViews();
        heroMarks.addView(ui.marks(i));
        heroLogos.removeAllViews();
        if (!i.image.isEmpty()) for (String url : new String[]{i.homeLogo, i.awayLogo}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(38), ui.dp(38));
            p.rightMargin = ui.dp(10);
            heroLogos.addView(ui.logo(url, 38), p);
        }
        heroTitle.setText(i.title());
        heroInfo.setText(i.league + "  ·  " + i.date() + (i.score().isEmpty() ? "" : "  ·  " + i.score()));
        heroHint.setText(i.isUpcoming() || !i.hasStream() ? "OK: Teamseite oder merken" : "OK: abspielen    OK halten: Teamseite oder merken");
        removeCallbacks(loadBackdrop);
        postDelayed(loadBackdrop, 250); // beim schnellen Blaettern nicht jedes Bild laden
    }

    private void loadBackdrop() {
        clearBackdrop();
        if (hero == null) return;
        stage.setAlpha(0f);
        stage.animate().alpha(1f).setDuration(500).start();
        heroTeams.setAlpha(0f);
        heroTeams.animate().alpha(1f).setDuration(500).start();
        if (hero.image.isEmpty()) {
            ui.teamColors(stage, hero, 0);
            heroTeams.addView(ui.logo(hero.homeLogo, 128), new LinearLayout.LayoutParams(ui.dp(128), ui.dp(128)));
            TextView middle = ui.text(hero.isUpcoming() ? hero.clockTime() : hero.score().isEmpty() ? "–" : hero.score(), 40, Color.WHITE, true);
            middle.setPadding(ui.dp(22), 0, ui.dp(22), 0);
            heroTeams.addView(middle);
            heroTeams.addView(ui.logo(hero.awayLogo, 128), new LinearLayout.LayoutParams(ui.dp(128), ui.dp(128)));
        } else {
            Images.into(backdrop, hero.image, ui.dp(640));
            backdrop.setScaleX(1f);
            backdrop.setScaleY(1f);
            backdrop.animate().scaleX(1.06f).scaleY(1.06f).setDuration(SLIDE_MS + 1000).start(); // langsamer Zoom
        }
    }

    private void clearBackdrop() {
        backdrop.animate().cancel();
        backdrop.setTag(null);
        backdrop.setImageDrawable(null);
        heroTeams.removeAllViews();
        stage.setBackground(null);
    }

    /** Solange oben auf «Start» oder «IFF» nichts gewaehlt ist, wechselt der Kopfbereich durch die wichtigsten Videos. */
    private void nextSlide() {
        if (!hasSlides() || focusedRow() >= 0 || !isShown()) return;
        slide++;
        hero = null;
        showPageHero();
    }

    private void showDots(int count, int at) {
        dots.removeAllViews();
        for (int i = 0; i < count && count > 1; i++) {
            View v = new View(activity);
            v.setBackground(ui.shape(i == at ? Color.WHITE : Color.argb(90, 255, 255, 255), 4));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ui.dp(i == at ? 18 : 6), ui.dp(6));
            p.leftMargin = ui.dp(6);
            dots.addView(v, p);
        }
    }

    private boolean hasSlides() { return team == null && (tab.equals(START) || tab.equals(WORLD)); }

    private List<Item> slides() {
        if (tab.equals(WORLD)) {
            List<Item> world = library.streams(i -> i.iff && i.hasStream());
            world = new ArrayList<>(world.subList(0, Math.min(2, world.size())));
            for (String name : library.tournaments()) { // von jedem Turnier das neuste Video
                library.videos(Item.HIGHLIGHT, i -> i.iff && i.league.equals(name)).stream().limit(2).forEach(world::add);
            }
            return world.subList(0, Math.min(SLIDES, world.size()));
        }
        List<Item> all = new ArrayList<>(library.streams(i -> (i.isTop() || i.iff) && i.isLive() && i.hasStream()));
        List<Item> next = library.streams(i -> i.isTop() && i.isUpcoming() && i.hasStream());
        List<Item> world = library.videos(Item.HIGHLIGHT, i -> i.iff);
        List<Item> latest = library.videos(Item.HIGHLIGHT, Item::isTop);
        all.addAll(latest.subList(0, Math.min(3, latest.size())));
        all.addAll(next.subList(0, Math.min(2, next.size())));
        all.addAll(world.subList(0, Math.min(1, world.size())));
        return all.subList(0, Math.min(SLIDES, all.size()));
    }

    /** Kopfbereich, solange kein Video gewaehlt ist. */
    private void showPageHero() {
        if (focusedRow() >= 0 && hero != null) return;
        removeCallbacks(nextSlide);
        List<Item> best = slides();
        if (hasSlides() && !best.isEmpty()) {
            int at = slide % best.size();
            showHero(best.get(at));
            heroHint.setText(tab.equals(WORLD) ? "▼ Videos auswählen    Highlights sind gratis, ganze Spiele brauchen meist einen Pass" : "▼ Videos auswählen");
            showDots(best.size(), at);
            postDelayed(nextSlide, SLIDE_MS);
            return;
        }
        showDots(0, 0);
        hero = null;
        removeCallbacks(loadBackdrop);
        clearBackdrop();
        stage.setAlpha(1f);
        stage.setBackground(new GradientDrawable(GradientDrawable.Orientation.TR_BL,
                new int[]{Color.rgb(40, 72, 130), Color.rgb(20, 28, 46), Ui.BACKGROUND}));
        heroMarks.removeAllViews();
        heroBadge.setVisibility(GONE);
        heroLogos.removeAllViews();
        heroHint.setText("");
        if (team != null) {
            heroTitle.setText(team);
            heroInfo.setText(library.record(team));
            String logo = library.clubs(library.team(team)).get(team);
            if (logo != null) heroTeams.addView(ui.logo(logo, 150), new LinearLayout.LayoutParams(ui.dp(150), ui.dp(150)));
            heroTeams.setAlpha(1f);
            return;
        }
        switch (tab) {
            case START:
                heroTitle.setText("Unihockey TV");
                heroInfo.setText(status);
                break;
            case WORLD:
                heroTitle.setText("International");
                heroInfo.setText(status);
                break;
            case PROGRAMME:
                heroTitle.setText("Programm");
                heroInfo.setText(library.isEmpty() ? status : "Alle Livestreams der nächsten Spieltage: Schweiz, IFF und Bundesliga");
                break;
            case GERMANY:
                heroTitle.setText("Bundesliga");
                heroInfo.setText("Deutschland, Frauen und Männer. Alle Heimspiele laufen gratis auf YouTube.");
                break;
            case LEAGUES:
                heroTitle.setText(league == null ? "Ligen" : league);
                heroInfo.setText(library.isEmpty() ? status : "Liga wählen und mit OK öffnen");
                heroHint.setText(library.isEmpty() ? "" : "OK halten: Liga merken");
                break;
            case FAVORITES:
                heroTitle.setText("Favoriten");
                heroInfo.setText(library.isEmpty() ? status : "Teams unten mit OK auswählen. OK halten öffnet die Teamseite.");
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
