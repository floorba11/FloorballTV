package ch.floorba11.unihockeytv;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ein Video der Mediathek: Livestream (laufend oder geplant), Highlight oder Wiederholung. */
final class Item {
    static final String PLANNED = "geplant", HIGHLIGHT = "highlight", REPLAY = "wiederholung", LIVE = "live";
    private static final String SITE = "https://myapp.swissunihockey.ch/game-view/";
    private static final Pattern FILE = Pattern.compile("([\\w.-]+)(\\?.*)?$");
    private static final long GAME_MS = 150 * 60 * 1000;

    final JSONObject json;
    final String kind, league, home, away, homeLogo, awayLogo, image;
    final long time;

    Item(JSONObject o, String kind) {
        json = o;
        this.kind = o.optBoolean("live") ? LIVE : kind;
        league = leagueName(o.optString("liga"));
        home = o.optString("heim");
        away = o.optString("gast");
        homeLogo = o.optString("heimLogo");
        awayLogo = o.optString("gastLogo");
        time = o.optLong("zeit");
        String url = o.optString("bild");
        image = url.contains("/defaultimages/") ? "" : url; // Platzhalter; dafuer zeigen wir die Logos
        try {
            o.put("art", this.kind);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    String key() { return kind + json.optInt("spiel") + "/" + json.optInt("medium"); }

    /** Die zwei obersten Ligen: nur sie erscheinen auf Start und bei den Favoriten. */
    boolean isTop() { return Library.TOP.contains(league); }

    boolean hasStream() { return json.optBoolean("stream", true); }

    /** Laeuft gerade, oder ist angesetzt und sollte jetzt laufen. */
    boolean isLive() {
        long since = System.currentTimeMillis() - time;
        return kind.equals(LIVE) || kind.equals(PLANNED) && hasStream() && since >= 0 && since < GAME_MS;
    }

    boolean isUpcoming() { return kind.equals(PLANNED) && time > System.currentTimeMillis(); }

    boolean isOver() { return kind.equals(PLANNED) && System.currentTimeMillis() - time >= GAME_MS; }

    String title() { return home + " – " + away; }

    String score() {
        String h = json.optString("heimTore"), a = json.optString("gastTore");
        return h.isEmpty() || a.isEmpty() || isUpcoming() ? "" : h + ":" + a;
    }

    String badge() {
        if (isLive()) return "LIVE";
        if (kind.equals(PLANNED)) return hasStream() ? "LIVESTREAM" : "SPIEL";
        return kind.equals(HIGHLIGHT) ? "HIGHLIGHTS" : "WIEDERHOLUNG";
    }

    String date() {
        Calendar day = Calendar.getInstance(), now = Calendar.getInstance();
        day.setTimeInMillis(time);
        String clock = new SimpleDateFormat("HH:mm", Locale.GERMAN).format(new Date(time));
        if (sameDay(day, now)) return "Heute " + clock;
        now.add(Calendar.DAY_OF_YEAR, 1);
        if (sameDay(day, now)) return "Morgen " + clock;
        String date = new SimpleDateFormat("EE d. MMM", Locale.GERMAN).format(new Date(time)).replace(".,", ",");
        return isUpcoming() ? date + ", " + clock : date;
    }

    String url() {
        int medium = json.optInt("medium");
        return SITE + json.optInt("spiel") + (medium > 0 ? "/" + medium : "");
    }

    /** Teil der Bildadresse, an dem player.js das richtige Video erkennt. */
    String marker() {
        Matcher m = FILE.matcher(image);
        return kind.equals(HIGHLIGHT) && m.find() ? m.group(1) : "livestreams/";
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private static String leagueName(String s) {
        return s.replaceAll("\\s*20\\d\\d/\\d\\d$", "").replaceAll("(\\s+Liga)?\\s+Gruppe \\d+$", "")
                .replace("Lidl Unihockey Prime League Women", "L-UPL Frauen")
                .replace("Lidl Unihockey Prime League Men", "L-UPL Männer")
                .replace("Nationalliga B", "NLB")
                .replaceAll("^Mobiliar Unihockey Cup (\\S+) Cup$", "Schweizer Cup $1")
                .replaceAll("^Mobiliar Ligacup (\\S+) Cup$", "Ligacup $1").trim();
    }
}
