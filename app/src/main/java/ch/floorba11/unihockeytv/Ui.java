package ch.floorba11.unihockeytv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Bausteine der Oberflaeche: Karten, Pillen und Logos mit einheitlichem Fokus. */
final class Ui {
    static final int BACKGROUND = Color.rgb(10, 11, 14), GREY = Color.argb(170, 255, 255, 255);
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, FILL = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int CARD = 208, CARD_HEIGHT = 117;
    private static final int RED = Color.rgb(229, 9, 32), ORANGE = Color.rgb(214, 120, 0), GLASS = Color.argb(38, 255, 255, 255);

    private final Context c;
    private final float density;

    Ui(Context c) {
        this.c = c;
        density = c.getResources().getDisplayMetrics().density;
    }

    int dp(float v) { return Math.round(v * density); }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    TextView badge(Item i) {
        TextView t = text("", 10, Color.WHITE, true);
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(7), dp(3), dp(7), dp(3));
        setBadge(t, i);
        return t;
    }

    void setBadge(TextView t, Item i) {
        t.setText(i.badge());
        t.setBackground(shape(i.isBreak() ? ORANGE : i.isLive() && i.hasStream() ? RED : Color.argb(170, 20, 22, 28), 5));
    }

    /** Logo auf hellem Kreis, weil viele Logos dunkel sind. */
    ImageView logo(String url, int size) {
        ImageView v = new ImageView(c);
        v.setBackground(shape(Color.rgb(238, 240, 244), size));
        int pad = dp(size * 0.17f);
        v.setPadding(pad, pad, pad, pad);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Images.into(v, url, dp(size));
        return v;
    }

    /** Videokarte: Bild oder Logos, darunter Begegnung und Datum. */
    View card(Item i, boolean favorite) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);

        FrameLayout picture = new FrameLayout(c);
        round(picture, 10);
        GradientDrawable back = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(44, 52, 68), Color.rgb(20, 23, 31)});
        picture.setBackground(back);
        LinearLayout logos = new LinearLayout(c);
        logos.setGravity(Gravity.CENTER);
        logos.addView(logo(i.homeLogo, 60), new LinearLayout.LayoutParams(dp(60), dp(60)));
        boolean score = i.isLive() && !i.score().isEmpty();
        TextView versus = text(score ? i.score() : "–", score ? 26 : 20, score ? Color.WHITE : GREY, score);
        versus.setPadding(dp(12), 0, dp(12), 0);
        logos.addView(versus);
        logos.addView(logo(i.awayLogo, 60), new LinearLayout.LayoutParams(dp(60), dp(60)));
        picture.addView(logos, new FrameLayout.LayoutParams(FILL, FILL));
        ImageView image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Images.into(image, i.image, dp(CARD));
        picture.addView(image, new FrameLayout.LayoutParams(FILL, FILL));
        if (i.isLive() || i.isUpcoming()) {
            TextView badge = badge(i);
            if (!i.isLive()) badge.setText(i.date());
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(WRAP, WRAP);
            p.setMargins(dp(8), dp(8), 0, 0);
            picture.addView(badge, p);
        }
        View frame = new View(c);
        picture.addView(frame, new FrameLayout.LayoutParams(FILL, FILL));
        card.addView(picture, new LinearLayout.LayoutParams(FILL, dp(CARD_HEIGHT)));

        TextView title = text((favorite ? "★ " : "") + i.title(), 13, Color.WHITE, true);
        title.setPadding(dp(2), dp(8), 0, 0);
        TextView info = text(i.league + (!i.hasStream() ? "  ·  ohne Livestream" : i.isUpcoming() || i.isLive() ? "" : "  ·  " + i.date()), 11.5f, GREY, false);
        info.setPadding(dp(2), dp(1), 0, 0);
        card.addView(title);
        card.addView(info);
        focusable(card, dp(CARD), 7, 1.07f, on -> {
            frame.setBackground(on ? stroke(10) : null);
            picture.setElevation(on ? dp(12) : 0);
        });
        return card;
    }

    /** Schaltflaeche; markiert = ausgewaehlt, auch wenn der Fokus woanders ist. */
    TextView pill(String label, boolean marked) {
        TextView t = text(label, 14, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(8), dp(16), dp(8));
        focusable(t, WRAP, 4, 1.06f, on -> stylePill(t, on, t.isSelected()));
        t.setSelected(marked);
        stylePill(t, false, marked);
        return t;
    }

    void stylePill(TextView t, boolean focused, boolean marked) {
        t.setTextColor(focused ? Color.BLACK : Color.WHITE);
        t.setBackground(shape(focused ? Color.WHITE : marked ? Color.argb(80, 255, 255, 255) : GLASS, 30));
    }

    /** Taste der Suche. */
    TextView key(String label, int width) {
        TextView t = text(label, 16, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(36));
        focusable(t, dp(width), 2, 1.15f, on -> {
            t.setTextColor(on ? Color.BLACK : Color.WHITE);
            t.setBackground(shape(on ? Color.WHITE : GLASS, 8));
        });
        return t;
    }

    /** Vereinslogo zum Ein- und Ausschalten als Favorit. */
    View club(String name, String logo, boolean favorite) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout circle = new FrameLayout(c);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER);
        circle.addView(logo(logo, 64), lp);
        box.addView(circle, new LinearLayout.LayoutParams(dp(72), dp(72)));
        TextView label = text((favorite ? "★ " : "") + name, 11, favorite ? Color.WHITE : GREY, favorite);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, dp(5), 0, 0);
        box.addView(label, new LinearLayout.LayoutParams(FILL, WRAP));
        focusable(box, dp(104), 5, 1.08f, on -> circle.setBackground(
                shape(on ? Color.WHITE : favorite ? RED : Color.TRANSPARENT, 36)));
        return box;
    }

    private interface Focus { void changed(boolean on); }

    private void focusable(View v, int width, int margin, float scale, Focus look) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setDefaultFocusHighlightEnabled(false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, WRAP);
        p.setMargins(dp(margin), dp(6), dp(margin), dp(6));
        v.setLayoutParams(p);
        look.changed(false);
        v.setOnFocusChangeListener((x, on) -> {
            look.changed(on);
            x.animate().scaleX(on ? scale : 1).scaleY(on ? scale : 1).setDuration(150).start();
        });
    }

    GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private GradientDrawable stroke(int radius) {
        GradientDrawable g = shape(Color.TRANSPARENT, radius);
        g.setStroke(dp(2.5f), Color.WHITE);
        return g;
    }

    private void round(View v, int radius) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(radius));
            }
        });
    }
}
