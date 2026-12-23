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
    static final String SWISS = "https://myapp.swissunihockey.ch", IFF = "https://app.floorball.sport";
    /** Zustand des Passes: noch nicht geprueft, gratis, gekauft oder zu kaufen. */
    static final String UNKNOWN = "", FREE = "gratis", OWNED = "da", NEEDED = "noetig";
    private static final Pattern FILE = Pattern.compile("([\\w.-]+)(\\?.*)?$");
    private static final long GAME_MS = 180 * 60 * 1000;
    private static final int PERIOD_S = 20 * 60, FINISHED = 3;

    final JSONObject json;
    final String kind, league, home, away, homeLogo, awayLogo, image;
    final long time;
    final boolean iff;

    Item(JSONObject o, String kind) {
        json = o;
        this.kind = o.optBoolean("live") ? LIVE : kind;
        league = leagueName(o.optString("liga"));
        iff = o.optBoolean("iff");
        home = iff ? Countries.german(o.optString("heim")) : o.optString("heim");
        away = iff ? Countries.german(o.optString("gast")) : o.optString("gast");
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

    String key() { return kind + (iff ? "iff" : "") + json.optInt("spiel") + "/" + json.optInt("medium"); }

    /** Nummern kommen auf beiden Seiten vor, darum gehoert die Seite dazu. */
    boolean sameGame(Item o) { return iff == o.iff && json.optInt("spiel") == o.json.optInt("spiel"); }

    String gameUrl() { return (iff ? IFF : SWISS) + "/game-view/" + json.optInt("spiel"); }

    /** Bei der IFF braucht man fuer Livestreams und Wiederholungen meist einen Pass, Highlights sind gratis. */
    boolean mayNeedPass() { return iff && !kind.equals(HIGHLIGHT) && hasStream(); }

    String pass() { return json.optString("pass"); }

    boolean isPassChecked(long maxAge) { return System.currentTimeMillis() - json.optLong("passZeit") < maxAge; }

    /** Die zwei obersten Ligen: nur sie erscheinen auf Start und bei den Favoriten. */
    boolean isTop() { return Library.TOP.contains(league); }

    boolean hasStream() { return json.optBoolean("stream", true); }

    /** Laeuft gerade, oder ist angesetzt und sollte jetzt laufen. */
    boolean isLive() {
        long since = System.currentTimeMillis() - time;
        if (isFinished()) return false;
        return kind.equals(LIVE) || kind.equals(PLANNED) && since >= 0 && since < GAME_MS;
    }

    boolean isUpcoming() { return kind.equals(PLANNED) && time > System.currentTimeMillis(); }

    boolean isOver() {
        return isFinished() && !kind.equals(HIGHLIGHT) && !kind.equals(REPLAY)
                || kind.equals(PLANNED) && System.currentTimeMillis() - time >= GAME_MS;
    }

    private boolean isFinished() { return json.optInt("status") == FINISHED; }

    /** Stand der Spieluhr in Sekunden; laeuft sie, wird die Zeit seit der letzten Meldung dazugezaehlt. */
    private int clock() {
        int s = json.optInt("uhr"), max = json.optInt("uhrMax");
        long since = json.optLong("uhrZeit");
        if (json.optBoolean("uhrLaeuft") && since > 0) s += (int) Math.max(0, (System.currentTimeMillis() - since) / 1000);
        return max > 0 ? Math.min(s, max) : s;
    }

    /**
     * Drittelspause: Die Uhr steht am Ende eines Drittels. Hat der Speaker sie kurz vorher angehalten,
     * gilt es als Pause, sobald sie mehrere Minuten steht.
     */
    boolean isBreak() {
        int s = clock(), max = json.optInt("uhrMax"), left = (PERIOD_S - s % PERIOD_S) % PERIOD_S;
        if (!isLive() || s == 0) return false;
        if (max > 0 && s >= max) return true;
        boolean standsLong = System.currentTimeMillis() - json.optLong("uhrZeit") > 4 * 60 * 1000;
        return !json.optBoolean("uhrLaeuft") && (left == 0 || left <= 60 && standsLong);
    }

    /** «LIVE 34'», «PAUSE nach 1. Drittel»; ohne Stream «LÄUFT 34'». */
    private String liveBadge() {
        int s = clock();
        if (isBreak()) return s >= 3 * PERIOD_S ? "ENDE 3. DRITTEL" : "PAUSE NACH " + Math.max(1, Math.round((float) s / PERIOD_S)) + ". DRITTEL";
        return (hasStream() ? "LIVE" : "LÄUFT") + (s > 0 ? "  " + s / 60 + "'" : "");
    }

    /** Anteil der gespielten Zeit, 0 bis 1. */
    float progress() { return isLive() ? Math.min(1, clock() / (3f * PERIOD_S)) : 0; }

    /** «19:00» */
    String clockTime() { return new SimpleDateFormat("HH:mm", Locale.GERMAN).format(new Date(time)); }

    /** Kennzeichen fuer den Pass der IFF; leer, wenn es keinen braucht. */
    String passBadge() {
        if (!mayNeedPass()) return "";
        switch (pass()) {
            case FREE: return "GRATIS";
            case OWNED: return "PASS ✓";
            case NEEDED: return "PASS NÖTIG";
            default: return "MIT PASS";
        }
    }

    String title() { return home + " – " + away; }

    String score() {
        String h = json.optString("heimTore"), a = json.optString("gastTore");
        return h.isEmpty() || a.isEmpty() || isUpcoming() ? "" : h + ":" + a;
    }

    String badge() {
        if (isLive()) return liveBadge();
        if (kind.equals(PLANNED)) return hasStream() ? "LIVESTREAM" : "SPIEL";
        return kind.equals(HIGHLIGHT) ? "HIGHLIGHTS" : "WIEDERHOLUNG";
    }

    String date() {
        Calendar day = Calendar.getInstance(), now = Calendar.getInstance();
        day.setTimeInMillis(time);
        String clock = clockTime();
        if (sameDay(day, now)) return "Heute " + clock;
        now.add(Calendar.DAY_OF_YEAR, 1);
        if (sameDay(day, now)) return "Morgen " + clock;
        String date = new SimpleDateFormat("EE d. MMM", Locale.GERMAN).format(new Date(time)).replace(".,", ",");
        return isUpcoming() ? date + ", " + clock : date;
    }

    String url() {
        int medium = json.optInt("medium");
        return gameUrl() + (medium > 0 ? "/" + medium : "");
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
