package ch.floorba11.unihockeytv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Ein Turnier der IFF aus turniere.json. nummer ist die Zahl in app.floorball.sport/league-organizer/217. */
final class Tournament {
    private static final int SOON_DAYS = 60;

    final int id;
    final String name;
    private final LocalDate from, to;

    private Tournament(JSONObject o) throws JSONException {
        id = o.getInt("nummer");
        name = o.getString("name");
        try {
            from = LocalDate.parse(o.getString("von"));
            to = LocalDate.parse(o.getString("bis"));
        } catch (DateTimeParseException e) {
            throw new JSONException(e.getMessage());
        }
    }

    static List<Tournament> parse(String json) throws JSONException {
        JSONArray a = new JSONArray(json);
        List<Tournament> list = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) list.add(new Tournament(a.getJSONObject(i)));
        return list;
    }

    /** Laeuft oder beginnt bald: Spielplan laden. */
    boolean hasFixtures() {
        LocalDate now = LocalDate.now();
        return !now.isAfter(to.plusDays(1)) && !now.isBefore(from.minusDays(SOON_DAYS));
    }

    boolean hasVideos() { return !LocalDate.now().isBefore(from); }
}
