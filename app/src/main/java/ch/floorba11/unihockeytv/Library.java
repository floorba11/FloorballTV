package ch.floorba11.unihockeytv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Alle bekannten Videos und die Favoriten, gespeichert auf dem Geraet. */
final class Library {
    static final List<String> TOP = Arrays.asList("L-UPL Männer", "L-UPL Frauen", "NLB Männer", "NLB Frauen");
    private static final int MAX_PER_KIND = 400, MAX_SCORES = 10, MAX_PASSES = 10;
    private static final long MINUTE_MS = 60_000, PASS_RETRY_MS = 30 * MINUTE_MS, PASS_VALID_MS = 24 * 60 * MINUTE_MS,
            PASS_RANGE_MS = 45L * 24 * 60 * MINUTE_MS;
    private static final List<String> TOP_LEAGUES = Arrays.asList(
            "L-UPL Männer", "L-UPL Frauen", "Schweizer Cup Männer", "Schweizer Cup Frauen", "NLB Männer", "NLB Frauen");

    private static Library shared;

    private final SharedPreferences prefs;
    private final Map<String, Item> items = new LinkedHashMap<>();
    private final Set<String> favorites;

    /** Startbildschirm und Player teilen sich eine Sammlung. */
    static Library get(Context c) {
        if (shared == null) shared = new Library(c.getApplicationContext().getSharedPreferences("MainActivity", Context.MODE_PRIVATE));
        return shared;
    }

    private Library(SharedPreferences prefs) {
        this.prefs = prefs;
        favorites = new HashSet<>(prefs.getStringSet("favoriten", Collections.emptySet()));
        try {
            JSONArray a = new JSONArray(prefs.getString("medien", "[]"));
            for (int i = 0; i < a.length(); i++) {
                Item item = new Item(a.getJSONObject(i), a.getJSONObject(i).optString("art"));
                if (!item.kind.equals(Item.LIVE)) items.put(item.key(), item); // Live ist nach dem Neustart veraltet
            }
        } catch (JSONException e) {
            items.clear();
        }
    }

    /**
     * Laufende und geplante Spiele werden ersetzt, Highlights und Wiederholungen gesammelt.
     * Mit league stammt die Liste aus dem ganzen Spielplan dieser Liga.
     */
    void update(String kind, String league, List<Item> fresh) {
        Map<String, Item> before = new LinkedHashMap<>(items);
        if (kind.equals(Item.LIVE)) items.values().removeIf(i -> i.kind.equals(kind));
        if (kind.equals(Item.PLANNED)) {
            items.values().removeIf(i -> i.kind.equals(kind) && !i.german && (league == null ? !i.isTop() && !i.iff : i.league.equals(league)));
        }
        for (Item i : fresh) {
            Item old = before.get(i.key());
            if (old != null) copyPass(old.json, i.json);
            if (kind.equals(Item.PLANNED) && league == null) items.putIfAbsent(i.key(), i); // der Spielplan weiss mehr
            else items.put(i.key(), i);
        }
        List<Item> same = items.values().stream().filter(i -> i.kind.equals(kind))
                .sorted((a, b) -> important(a) != important(b) ? (important(a) ? -1 : 1) : Long.compare(b.time, a.time))
                .collect(Collectors.toList());
        for (Item old : same.subList(Math.min(MAX_PER_KIND, same.size()), same.size())) items.remove(old.key());
        save();
    }

    /** Ganzer Spielplan der Bundesliga; was wir ueber laufende Spiele wissen, bleibt. */
    void germanSchedule(List<Item> fresh) {
        Map<String, Item> before = new LinkedHashMap<>(items);
        items.values().removeIf(i -> i.german && i.kind.equals(Item.PLANNED) && !i.isLive());
        for (Item i : fresh) {
            Item old = before.get(i.key());
            if (old != null) copy(old.json, i.json, "status", "heimTore", "gastTore", "abschnitt", "link", "ligaNr");
            items.put(i.key(), i);
        }
        save();
    }

    /** Heutige Spiele der Bundesliga und Aufzeichnungen der letzten Tage. */
    void germanLive(List<Item> fresh) {
        for (Item i : fresh) {
            if (i.kind.equals(Item.REPLAY)) items.remove(Item.PLANNED + i.key().substring(Item.REPLAY.length()));
            if (!i.kind.equals(Item.REPLAY) || !i.image.isEmpty()) items.put(i.key(), i); // ohne Video keine Aufzeichnung
        }
        save();
    }

    private void save() {
        JSONArray a = new JSONArray();
        for (Item i : items.values()) a.put(i.json);
        prefs.edit().putString("medien", a.toString()).apply();
    }

    private static boolean important(Item i) { return i.isTop() || i.iff || i.german; }

    Item find(String key) { return items.get(key); }

    boolean isEmpty() { return items.isEmpty(); }

    /** Laufende Spiele mit Stream, dann solche in der Pause, dann ohne Stream, dann die kommenden. */
    private static int order(Item i) { return !i.isLive() ? 3 : !i.hasStream() ? 2 : i.isBreak() ? 1 : 0; }

    /** Laufende Spiele der obersten Ligen und der IFF, ein Eintrag pro Spiel. */
    List<Item> currentGames() {
        return games(i -> (i.isTop() || i.iff) && i.isLive(), MAX_SCORES);
    }

    boolean hasGermanGame() { return items.values().stream().anyMatch(i -> i.german && i.isLive()); }

    /** IFF-Spiele, bei denen unbekannt ist, ob es einen Pass braucht. Das Naechste zuerst. */
    List<Item> gamesWithoutPassInfo() {
        long now = System.currentTimeMillis();
        return games(i -> i.mayNeedPass() && !i.isLive() && !i.isOver() && Math.abs(i.time - now) < PASS_RANGE_MS
                && !i.isPassChecked(i.pass().equals(Item.UNKNOWN) ? PASS_RETRY_MS : PASS_VALID_MS), MAX_PASSES);
    }

    private List<Item> games(Predicate<Item> filter, int limit) {
        long now = System.currentTimeMillis();
        List<Item> found = new ArrayList<>();
        items.values().stream().filter(filter).sorted((a, b) -> Long.compare(Math.abs(a.time - now), Math.abs(b.time - now)))
                .forEach(i -> { if (found.size() < limit && found.stream().noneMatch(i::sameGame)) found.add(i); });
        return found;
    }

    /** Resultat, Spieluhr und Paesse uebernehmen. */
    void score(Item game, JSONObject state) {
        JSONObject passes = state.optJSONObject("paesse");
        state.remove("paesse");
        try {
            for (Item i : items.values()) {
                if (!i.sameGame(game)) continue;
                if (i.mayNeedPass() && passes != null) {
                    i.json.put("pass", passes.optString(String.valueOf(i.json.optInt("medium")), Item.UNKNOWN));
                    i.json.put("passZeit", System.currentTimeMillis());
                }
                if (!i.kind.equals(Item.LIVE) && !i.kind.equals(Item.PLANNED)) continue;
                for (Iterator<String> k = state.keys(); k.hasNext(); ) {
                    String key = k.next();
                    i.json.put(key, state.opt(key));
                }
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        save();
    }

    void passUnknown(Item game) {
        try {
            for (Item i : items.values()) if (i.sameGame(game) && i.mayNeedPass()) i.json.put("passZeit", System.currentTimeMillis());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        save();
    }

    /** Beim naechsten Mal neu pruefen, zum Beispiel weil der Pass inzwischen gekauft sein koennte. */
    void forgetPass(Item game) {
        for (Item i : items.values()) if (i.sameGame(game)) i.json.remove("passZeit");
        save();
    }

    private static void copyPass(JSONObject from, JSONObject to) { copy(from, to, "pass", "passZeit"); }

    private static void copy(JSONObject from, JSONObject to, String... keys) {
        try {
            for (String key : keys) to.put(key, from.opt(key));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Laufende Spiele zuerst, danach die naechsten. */
    List<Item> streams(Predicate<Item> filter) {
        List<Item> live = items.values().stream().filter(i -> i.kind.equals(Item.LIVE)).collect(Collectors.toList());
        return items.values().stream().filter(filter)
                .filter(i -> i.kind.equals(Item.LIVE) && !i.isOver()
                        || i.kind.equals(Item.PLANNED) && !i.isOver() && live.stream().noneMatch(i::sameGame))
                .sorted((a, b) -> order(a) != order(b) ? order(a) - order(b) : Long.compare(a.time, b.time))
                .collect(Collectors.toList());
    }

    /** Andere Spiele, zu denen man jetzt umschalten kann. */
    List<Item> running() { return streams(i -> i.isWatchable() && i.isLive()); }

    /** Kommende und laufende Livestreams nach Tag, hoechstens so viele Tage. */
    Map<String, List<Item>> programme(int days) {
        Map<String, List<Item>> all = new LinkedHashMap<>();
        items.values().stream().filter(i -> (i.isTop() || i.iff || i.german) && i.hasStream() && (i.isLive() || i.isUpcoming()))
                .sorted((a, b) -> Long.compare(a.time, b.time)).forEach(i -> {
                    if (all.size() < days || all.containsKey(i.day())) all.computeIfAbsent(i.day(), d -> new ArrayList<>());
                    List<Item> day = all.get(i.day());
                    if (day != null && day.stream().noneMatch(i::sameGame)) day.add(i);
                });
        return all;
    }

    /** Neuste zuerst. */
    List<Item> videos(String kind, Predicate<Item> filter) {
        long now = System.currentTimeMillis();
        return items.values().stream().filter(i -> i.kind.equals(kind) && i.time <= now).filter(filter)
                .sorted((a, b) -> Long.compare(b.time, a.time)).collect(Collectors.toList());
    }

    List<String> leagues() {
        List<String> all = items.values().stream().filter(i -> !i.iff && !i.german).map(i -> i.league).filter(l -> !l.isEmpty()).distinct()
                .sorted().collect(Collectors.toList());
        all.sort((a, b) -> rank(a) - rank(b)); // stabil: sonst alphabetisch
        return all;
    }

    /** Turniere der IFF, das neuste zuerst. */
    List<String> tournaments() {
        return items.values().stream().filter(i -> i.iff).sorted((a, b) -> Long.compare(b.time, a.time))
                .map(i -> i.league).distinct().collect(Collectors.toList());
    }

    private int rank(String league) {
        if (favorites.contains(league)) return -1;
        int i = TOP_LEAGUES.indexOf(league);
        return i < 0 ? TOP_LEAGUES.size() : i;
    }

    /** Teams der passenden Spiele: Name zu Logo, alphabetisch, Favoriten zuerst. */
    Map<String, String> clubs(Predicate<Item> filter) {
        Map<String, String> all = new TreeMap<>();
        for (Item i : items.values()) {
            if (!filter.test(i)) continue;
            all.put(i.home, i.homeLogo);
            all.put(i.away, i.awayLogo);
        }
        Map<String, String> sorted = new LinkedHashMap<>();
        all.forEach((name, logo) -> { if (isFavorite(name)) sorted.put(name, logo); });
        all.forEach(sorted::putIfAbsent);
        return sorted;
    }

    /** Spiele eines Teams; gibt es solche aus den wichtigen Ligen, dann ohne Junioren und zweite Mannschaften. */
    Predicate<Item> team(String name) {
        Predicate<Item> plays = i -> i.home.equals(name) || i.away.equals(name);
        boolean top = items.values().stream().anyMatch(i -> important(i) && plays.test(i));
        return i -> plays.test(i) && (!top || important(i));
    }

    /** «L-UPL Männer  ·  Letzte Spiele: 5:4 Sieg, 3:6 Niederlage»; das eigene Resultat steht vorne. */
    String record(String name) {
        List<Item> done = new ArrayList<>();
        items.values().stream().filter(team(name)).filter(i -> !i.isLive() && !i.score().isEmpty())
                .sorted((a, b) -> Long.compare(b.time, a.time)).forEach(i -> { if (done.stream().noneMatch(i::sameGame)) done.add(i); });
        String leagues = items.values().stream().filter(team(name)).map(i -> i.league).distinct().limit(3).collect(Collectors.joining(", "));
        String last = done.stream().limit(4).map(i -> {
            String[] goals = i.score().split(":");
            boolean home = i.home.equals(name);
            int own = number(goals[home ? 0 : 1]), other = number(goals[home ? 1 : 0]);
            return own + ":" + other + (own > other ? " Sieg" : own < other ? " Niederlage" : "");
        }).collect(Collectors.joining(", "));
        return leagues + (last.isEmpty() ? "" : "\nZuletzt: " + last);
    }

    private static int number(String s) { return s.matches("\\d{1,3}") ? Integer.parseInt(s) : 0; }

    boolean isFavorite(String name) { return favorites.contains(name); }

    boolean isFavorite(Item i) { return isFavorite(i.home) || isFavorite(i.away) || isFavorite(i.league); }

    boolean hasFavorites() { return !favorites.isEmpty(); }

    void toggleFavorite(String name) {
        if (!favorites.remove(name)) favorites.add(name);
        prefs.edit().putStringSet("favoriten", new HashSet<>(favorites)).apply();
    }

    /** Jedes Wort muss in Team oder Liga vorkommen; Umlaute und Gross-/Kleinschreibung sind egal. */
    static Predicate<Item> search(String query) {
        String[] words = plain(query).trim().split("\\s+");
        return i -> {
            String text = plain(i.home + " " + i.away + " " + i.league);
            return Arrays.stream(words).allMatch(text::contains);
        };
    }

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    static List<Item> concat(Collection<Item> a, Collection<Item> b) {
        List<Item> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}
