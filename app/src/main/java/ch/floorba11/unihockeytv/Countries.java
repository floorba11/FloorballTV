package ch.floorba11.unihockeytv;

import java.util.HashMap;
import java.util.Map;

/** Deutsche Namen der Nationalteams; die Seite der IFF ist englisch. */
final class Countries {
    private static final Map<String, String> NAMES = new HashMap<>();
    static {
        String[] pairs = {
                "Switzerland", "Schweiz", "Sweden", "Schweden", "Finland", "Finnland", "Czechia", "Tschechien",
                "Slovakia", "Slowakei", "Slovenia", "Slowenien", "Latvia", "Lettland", "Estonia", "Estland",
                "Norway", "Norwegen", "Denmark", "Dänemark", "Germany", "Deutschland", "Poland", "Polen",
                "Austria", "Österreich", "Hungary", "Ungarn", "Italy", "Italien", "France", "Frankreich",
                "Spain", "Spanien", "Belgium", "Belgien", "Netherlands", "Niederlande", "Great Britain", "Grossbritannien",
                "Iceland", "Island", "Lithuania", "Litauen", "Canada", "Kanada", "Australia", "Australien",
                "New Zealand", "Neuseeland", "Singapore", "Singapur", "Philippines", "Philippinen",
                "Korea", "Südkorea", "India", "Indien", "Hong Kong, China", "Hongkong", "Ivory Coast", "Elfenbeinküste"};
        for (int i = 0; i < pairs.length; i += 2) NAMES.put(pairs[i], pairs[i + 1]);
    }

    private Countries() { }

    static String german(String name) { return NAMES.getOrDefault(name, name); }
}
