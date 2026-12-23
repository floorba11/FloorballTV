package ch.floorba11.unihockeytv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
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
    private static final int MAX_PER_KIND = 300;
    private static final List<String> TOP_LEAGUES = Arrays.asList(
            "L-UPL Männer", "L-UPL Frauen", "Schweizer Cup Männer", "Schweizer Cup Frauen", "NLB Männer", "NLB Frauen");

    private final SharedPreferences prefs;
    private final Map<String, Item> items = new LinkedHashMap<>();
    private final Set<String> favorites;

    Library(SharedPreferences prefs) {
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
        if (kind.equals(Item.LIVE)) items.values().removeIf(i -> i.kind.equals(kind));
        if (kind.equals(Item.PLANNED)) {
            items.values().removeIf(i -> i.kind.equals(kind) && (league == null ? !i.isTop() : i.league.equals(league)));
        }
        for (Item i : fresh) {
            if (kind.equals(Item.PLANNED) && league == null) items.putIfAbsent(i.key(), i); // der Spielplan weiss mehr
            else items.put(i.key(), i);
        }
        List<Item> same = items.values().stream().filter(i -> i.kind.equals(kind))
                .sorted((a, b) -> a.isTop() != b.isTop() ? (a.isTop() ? -1 : 1) : Long.compare(b.time, a.time))
                .collect(Collectors.toList());
        for (Item old : same.subList(Math.min(MAX_PER_KIND, same.size()), same.size())) items.remove(old.key());
        JSONArray a = new JSONArray();
        for (Item i : items.values()) a.put(i.json);
        prefs.edit().putString("medien", a.toString()).apply();
    }

    boolean isEmpty() { return items.isEmpty(); }

    /** Laufende Streams zuerst, danach die naechsten. */
    List<Item> streams(Predicate<Item> filter) {
        Set<Integer> live = items.values().stream().filter(i -> i.kind.equals(Item.LIVE))
                .map(i -> i.json.optInt("spiel")).collect(Collectors.toSet());
        return items.values().stream().filter(filter)
                .filter(i -> i.kind.equals(Item.LIVE)
                        || i.kind.equals(Item.PLANNED) && !i.isOver() && !live.contains(i.json.optInt("spiel")))
                .sorted((a, b) -> a.isLive() != b.isLive() ? (a.isLive() ? -1 : 1) : Long.compare(a.time, b.time))
                .collect(Collectors.toList());
    }

    /** Neuste zuerst. */
    List<Item> videos(String kind, Predicate<Item> filter) {
        long now = System.currentTimeMillis();
        return items.values().stream().filter(i -> i.kind.equals(kind) && i.time <= now).filter(filter)
                .sorted((a, b) -> Long.compare(b.time, a.time)).collect(Collectors.toList());
    }

    List<String> leagues() {
        List<String> all = items.values().stream().map(i -> i.league).filter(l -> !l.isEmpty()).distinct()
                .sorted().collect(Collectors.toList());
        all.sort((a, b) -> rank(a) - rank(b)); // stabil: sonst alphabetisch
        return all;
    }

    private int rank(String league) {
        if (favorites.contains(league)) return -1;
        int i = TOP_LEAGUES.indexOf(league);
        return i < 0 ? TOP_LEAGUES.size() : i;
    }

    /** Vereine der zwei obersten Ligen: Name zu Logo, alphabetisch, Favoriten zuerst. */
    Map<String, String> clubs() {
        Map<String, String> all = new TreeMap<>();
        for (Item i : items.values()) {
            if (!i.isTop()) continue;
            all.put(i.home, i.homeLogo);
            all.put(i.away, i.awayLogo);
        }
        Map<String, String> sorted = new LinkedHashMap<>();
        all.forEach((name, logo) -> { if (isFavorite(name)) sorted.put(name, logo); });
        all.forEach(sorted::putIfAbsent);
        return sorted;
    }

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
