package ch.floorba11.unihockeytv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deutsche Bundesliga aus dem Saisonmanager. Der Spielplan kommt aus den oeffentlichen Kalender-Abos der Ligen,
 * Resultate und Streams liest LiveScores von der Seite «Heute live». Die uebrige Schnittstelle braucht einen Schluessel.
 * Nummern der Ligen und Logos stehen in bundesliga.json und wechseln jede Saison.
 */
final class Bundesliga {
    private static final String CALENDAR = Item.GERMANY + "/api/v2/calendar/leagues/%d.ics";
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final long GAME_MS = 3 * 60 * 60 * 1000;
    private static final Pattern SUMMARY = Pattern.compile("^(?:[^,]*, )?(.+?) - (.+) \\([^()]*\\)$"),
            YOUTUBE = Pattern.compile("(?:[?&]v=|/live/|youtu\\.be/|/embed/)([\\w-]{11})");

    private final Map<Integer, String> leagues = new LinkedHashMap<>();
    private final JSONObject logos;

    Bundesliga(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        JSONArray a = o.getJSONArray("ligen");
        for (int i = 0; i < a.length(); i++) leagues.put(a.getJSONObject(i).getInt("nummer"), a.getJSONObject(i).getString("name"));
        logos = o.getJSONObject("logos");
    }

    /** Die zuletzt von GitHub geladene Liste, sonst die aus der App. */
    static Bundesliga stored(Context c) {
        try {
            return new Bundesliga(c.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).getString("bundesliga", ""));
        } catch (JSONException e) {
            try {
                return new Bundesliga(Assets.read(c, "bundesliga.json"));
            } catch (JSONException broken) {
                throw new IllegalStateException(broken); // Datei gehoert zur App
            }
        }
    }

    /** Alle kommenden Spiele; nicht auf dem UI-Thread aufrufen. */
    List<Item> schedule() throws IOException {
        List<Item> all = new ArrayList<>();
        for (Map.Entry<Integer, String> league : leagues.entrySet()) {
            all.addAll(parse(Assets.download(String.format(Locale.ROOT, CALENDAR, league.getKey())), league.getKey(), league.getValue()));
        }
        return all;
    }

    private List<Item> parse(String calendar, int number, String league) throws IOException {
        if (!calendar.contains("BEGIN:VCALENDAR")) throw new IOException("Kein Kalender: " + league);
        List<Item> games = new ArrayList<>();
        Map<String, String> event = new LinkedHashMap<>();
        for (String line : calendar.replaceAll("\r?\n[ \t]", "").split("\r?\n")) { // lange Zeilen sind umgebrochen
            int colon = line.indexOf(':');
            if (colon > 0) event.put(line.substring(0, colon).split(";")[0], line.substring(colon + 1).replaceAll("\\\\(.)", "$1"));
            if (line.equals("BEGIN:VEVENT")) event.clear();
            if (!line.equals("END:VEVENT") || "CANCELLED".equals(event.get("STATUS"))) continue;
            Matcher teams = SUMMARY.matcher(event.getOrDefault("SUMMARY", ""));
            try {
                long time = LocalDateTime.parse(event.getOrDefault("DTSTART", ""), TIME).atZone(ZONE).toInstant().toEpochMilli();
                if (!teams.matches() || System.currentTimeMillis() - time > GAME_MS) continue;
                JSONObject o = new JSONObject().put("ligaNr", number).put("spiel", Integer.parseInt(event.getOrDefault("UID", "").replaceAll("\\D", "")))
                        .put("heim", teams.group(1)).put("gast", teams.group(2)).put("zeit", time);
                games.add(item(o, league, Item.PLANNED));
            } catch (DateTimeParseException | NumberFormatException | JSONException e) {
                // Spiel ohne Zeit oder Nummer weglassen
            }
        }
        return games;
    }

    /** Eintraege von der Seite «Heute live»: beendete Spiele werden zu Aufzeichnungen. */
    List<Item> live(JSONArray entries) throws JSONException {
        List<Item> games = new ArrayList<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject o = entries.getJSONObject(i);
            String league = leagues.get(o.optInt("ligaNr"));
            if (league == null) continue;
            boolean over = o.optInt("status") == Item.FINISHED;
            String video = youtube(o.optString("link"));
            if (over && !video.isEmpty()) o.put("bild", "https://i.ytimg.com/vi/" + video + "/hqdefault.jpg");
            games.add(item(o, league, over ? Item.REPLAY : Item.PLANNED));
        }
        return games;
    }

    private Item item(JSONObject o, String league, String kind) throws JSONException {
        o.put("de", true).put("liga", league).put("heimLogo", logo(o.getString("heim"))).put("gastLogo", logo(o.getString("gast")));
        return new Item(o, kind);
    }

    /** Zweite Mannschaften haben das Logo der ersten. */
    private String logo(String team) { return logos.optString(team, logos.optString(team.replaceAll(" II+$", ""))); }

    /** Nummer des YouTube-Videos, leer bei anderen Adressen. */
    static String youtube(String link) {
        Matcher m = YOUTUBE.matcher(link);
        return link.contains("youtu") && m.find() ? m.group(1) : "";
    }
}
