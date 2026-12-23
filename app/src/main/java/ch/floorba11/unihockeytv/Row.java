package ch.floorba11.unihockeytv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Waagrechte Reihe mit Titel; merkt sich das zuletzt gewaehlte Element. */
final class Row extends LinearLayout {
    static final int SIDE = 48;

    final String title;
    /** Raster (Tastatur, Vereine): hoch/runter bleibt in der Spalte statt beim gemerkten Element. */
    final boolean grid;
    private final LinearLayout strip;
    private final HorizontalScrollView scroll;
    private final int side;
    private int last;

    Row(Context c, Ui ui, String title, boolean grid) {
        super(c);
        this.title = title;
        this.grid = grid;
        side = ui.dp(SIDE);
        setOrientation(VERTICAL);
        setClipChildren(false);
        if (!title.isEmpty()) {
            TextView t = ui.text(title, 16, Color.WHITE, true);
            t.setPadding(side, ui.dp(8), 0, 0);
            addView(t);
        }
        strip = new LinearLayout(c);
        strip.setClipChildren(false);
        scroll = new HorizontalScrollView(c) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) { return 0; } // wir scrollen selbst
        };
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(side - ui.dp(7), 0, side, 0);
        scroll.addView(strip);
        addView(scroll);
    }

    Row add(View v) { strip.addView(v); return this; }

    int count() { return strip.getChildCount(); }

    View at(int i) { return strip.getChildAt(i); }

    int focusedIndex() { return strip.getFocusedChild() == null ? -1 : strip.indexOfChild(strip.getFocusedChild()); }

    void focus(int i) {
        if (count() == 0) return;
        last = Math.max(0, Math.min(count() - 1, i));
        View v = at(last);
        v.requestFocus();
        if (v.isLaidOut()) scroll.smoothScrollTo(v.getLeft() - side / 4, 0);
        else post(() -> scroll.scrollTo(v.getLeft() - side / 4, 0));
    }

    /** x: Mitte des bisherigen Elements auf dem Bildschirm. */
    void focusFrom(int x) {
        if (!grid) { focus(last); return; }
        int best = 0, distance = Integer.MAX_VALUE;
        for (int i = 0; i < count(); i++) {
            int d = Math.abs(center(at(i)) - x);
            if (d < distance) { distance = d; best = i; }
        }
        focus(best);
    }

    static int center(View v) {
        int[] p = new int[2];
        v.getLocationOnScreen(p);
        return p[0] + Math.round(v.getWidth() * v.getScaleX() / 2);
    }
}
