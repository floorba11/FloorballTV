package ch.floorba11.unihockeytv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Karte eines Spiels: Vorschaubild, Teams mit Logo und Resultat, Liga und Datum. */
final class GameCard extends LinearLayout {
    static final int ENDED = 3;
    private static final int WIDTH = 276;

    GameCard(Context c, JSONObject g) {
        super(c);
        setOrientation(VERTICAL);
        setFocusable(true);
        setClickable(true);
        setClipToOutline(true);
        int pad = dp(3);
        setPadding(pad, pad, pad, dp(10));
        LayoutParams own = new LayoutParams(dp(WIDTH), ViewGroup.LayoutParams.WRAP_CONTENT);
        own.setMargins(dp(8), dp(8), dp(8), dp(8));
        setLayoutParams(own);

        long time = g.optLong("zeit");
        boolean live = g.optBoolean("live");
        boolean upcoming = !live && g.optInt("status") != ENDED && time > System.currentTimeMillis();

        FrameLayout picture = new FrameLayout(c);
        picture.setBackgroundColor(Color.rgb(13, 34, 58));
        ImageView image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Images.into(image, g.optString("bild"), dp(WIDTH));
        picture.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView badge = text(live ? "LIVE" : upcoming ? "DEMNÄCHST" : "WIEDERHOLUNG", 11, Color.WHITE);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(7), dp(3), dp(7), dp(3));
        badge.setBackground(shape(live ? Color.rgb(214, 28, 44) : Color.argb(210, 8, 22, 38), 5));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.setMargins(dp(8), dp(8), 0, 0);
        picture.addView(badge, bp);
        addView(picture, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(152)));

        addView(team(g.optString("heim"), g.optString("heimLogo"), upcoming ? "" : g.optString("heimTore")));
        addView(team(g.optString("gast"), g.optString("gastLogo"), upcoming ? "" : g.optString("gastTore")));

        String league = g.optString("liga").replace("Lidl Unihockey Prime League", "L-UPL")
                .replaceAll("\\s*20\\d\\d/\\d\\d$", "");
        String date = new SimpleDateFormat("EE d.M. HH:mm", Locale.GERMAN).format(new Date(time));
        TextView info = text(date + "  ·  " + league, 12, Color.rgb(160, 180, 200));
        info.setPadding(dp(10), dp(7), dp(10), 0);
        addView(info);

        setOnFocusChangeListener((v, f) -> style(f));
        style(false);
    }

    private View team(String name, String logo, String goals) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(7), dp(10), 0);
        ImageView icon = new ImageView(getContext());
        Images.into(icon, logo, dp(24));
        row.addView(icon, new LayoutParams(dp(24), dp(24)));
        TextView label = text(name, 15, Color.WHITE);
        label.setPadding(dp(8), 0, dp(6), 0);
        row.addView(label, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView score = text(goals, 17, Color.WHITE);
        score.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(score);
        return row;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private void style(boolean focused) {
        GradientDrawable g = shape(focused ? Color.rgb(36, 74, 114) : Color.rgb(20, 44, 72), 12);
        g.setStroke(dp(3), focused ? Color.WHITE : Color.TRANSPARENT);
        setBackground(g);
        animate().scaleX(focused ? 1.05f : 1f).scaleY(focused ? 1.05f : 1f).setDuration(120).start();
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
