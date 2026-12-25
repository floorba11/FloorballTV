package ch.floorba11.unihockeytv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Leiste ueber dem Video mit den anderen laufenden Spielen; ohne solche mit den neusten Highlights. */
final class GameBar extends LinearLayout {
    private static final int MAX = 16;

    private final Activity activity;
    private final Ui ui;
    private final Library library;
    private final Consumer<Item> open, beside;
    private Row row;

    /** open: umschalten; beside: neben dem laufenden Video zeigen. */
    GameBar(Activity a, Library library, Consumer<Item> open, Consumer<Item> beside) {
        super(a);
        activity = a;
        ui = new Ui(a);
        this.library = library;
        this.open = open;
        this.beside = beside;
        setOrientation(VERTICAL);
        setClipChildren(false);
        setPadding(0, ui.dp(50), 0, ui.dp(18));
        setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF50A0B0E, 0xE60A0B0E, 0x000A0B0E}));
    }

    /** without: Schluessel der Spiele, die schon zu sehen sind. */
    void show(List<String> without, boolean split) {
        Object focused = row == null || row.focusedIndex() < 0 ? null : row.at(row.focusedIndex()).getTag();
        List<Item> games = library.running().stream().filter(i -> !without.contains(i.key())).collect(Collectors.toList());
        boolean live = !games.isEmpty();
        if (!live) {
            games = library.videos(Item.HIGHLIGHT, i -> i.isTop() || i.iff).stream()
                    .filter(i -> !without.contains(i.key())).collect(Collectors.toList());
        }
        removeAllViews();
        row = new Row(activity, ui, live ? "Andere Spiele, die jetzt laufen" : "Gerade läuft kein anderes Spiel. Neue Highlights:", false);
        int at = 0;
        for (Item i : games.subList(0, Math.min(MAX, games.size()))) {
            View card = ui.card(i, library.isFavorite(i), false);
            card.setTag(i.key());
            if (i.key().equals(focused)) at = row.count();
            card.setOnClickListener(v -> open.accept(i));
            card.setOnLongClickListener(v -> { if (!split) beside.accept(i); return true; });
            row.add(card);
        }
        addView(row);
        TextView hint = ui.text(split ? "OK: im gewählten Fenster zeigen      ▼: schliessen"
                : "OK: umschalten      ▲ oder OK halten: daneben zeigen      ▼: schliessen", 13, Color.argb(215, 255, 255, 255), false);
        hint.setPadding(ui.dp(Row.SIDE), ui.dp(4), 0, 0);
        addView(hint);
        setVisibility(VISIBLE);
        row.focus(at);
    }

    boolean isOpen() { return getVisibility() == VISIBLE; }

    void close() {
        removeAllViews();
        row = null;
        setVisibility(GONE);
    }

    /** Links, rechts und hoch; true = verarbeitet. */
    boolean key(int code) {
        int i = row.focusedIndex();
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && i > 0) row.focus(i - 1);
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT && i >= 0 && i < row.count() - 1) row.focus(i + 1);
        else if (code == KeyEvent.KEYCODE_DPAD_UP && i >= 0) row.at(i).performLongClick();
        else return code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_UP;
        return true;
    }
}
