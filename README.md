# Unihockey TV

Kiosk-App für den Chromecast mit Google TV (GZRNL): Swiss Unihockey und IFF, sonst nichts.
Erst Teil 1 und 2 machen und testen. Teil 3 sperrt das Gerät.

**Bedienung:** Oben die Reiter Start, Programm, Ligen, IFF, Bundesliga, Favoriten, Suche und Mehr (Webseiten, WLAN), darunter die Videos:
laufende und kommende Livestreams, Highlights, Wiederholungen. OK spielt ab, OK halten öffnet die Teamseite oder merkt Team oder Liga.
Laufende Spiele zeigen Resultat, Spielminute und «PAUSE»; Spiele in der Pause stehen hinter den laufenden.
Videos laufen im eigenen Player: OK = Pause, links/rechts = 10 Sekunden spulen (gedrückt halten: schneller),
runter = andere laufende Spiele, hoch = technische Angaben (nochmals hoch: Webseite), Zurück = Übersicht. Klappt das nicht, übernimmt die Webseite.
**Umschalten:** In der Leiste der anderen Spiele schaltet OK um, hoch (oder OK halten) zeigt das Spiel daneben. Bei zwei
Spielen wechseln links/rechts den Ton, OK macht das gewählte gross.
Start und Favoriten zeigen nur L-UPL und NLB, alle anderen Ligen stehen unter Ligen und Suche.
Der Reiter IFF zeigt die internationalen Turniere. Kennzeichen: «PASS NÖTIG» (gelb), «PASS ✓» und «GRATIS» (grün),
«MIT PASS» = noch nicht geprüft oder nicht angemeldet. Highlights der IFF sind gratis.

**Teamseite:** nächste Spiele, letzte Resultate, Highlights und ganze Spiele. Resultate gibt es nur von Spielen mit Video.

**Vom Handy steuern:** «Mehr» > «Mit dem Handy bedienen» zeigt einen QR-Code. `Remote.java` liefert dazu im eigenen WLAN eine
kleine Webseite (`app/src/main/assets/handy.html`, Port 8099). Der Zufallscode in der Adresse schützt sie; jedes Gerät behält seinen.

**Meldung vor Livestreams:** `tools/kalender.js` schreibt viermal täglich `kalender/l-upl.ics` und `kalender/nlb.ics`.
Auf dem iPhone abonnieren; «Erinnerungen entfernen» muss ausgeschaltet bleiben.

**Bundesliga (Deutschland):** Der Spielplan kommt aus den Kalender-Abos des Saisonmanagers, laufende Spiele, Resultate und
YouTube-Links von `saisonmanager.de/live` (`Bundesliga.java`, `bundesliga.js`). Die übrige Schnittstelle des Saisonmanagers
braucht einen Schlüssel und wird nicht benutzt. **Jede neue Saison** die Nummern der Ligen und bei Aufsteigern die Logos in
`app/src/main/assets/bundesliga.json` anpassen; die App übernimmt die Datei ohne Update.

**Neue IFF-Turniere** findet GitHub selbst: Jede Nacht sucht `tools/turniere.js` nach neuen Turnieren und ergänzt
`app/src/main/assets/turniere.json`. Die App übernimmt die Liste ohne Update. Namen darin darf man von Hand ändern.

**Woher die Videos kommen:** aus der Mediathek von Swiss Unihockey (`myapp.swissunihockey.ch`). `Feed.java` öffnet
sie verdeckt, `app/src/main/assets/medien.js` liest die Liste, `player.js` startet das Video. Baut Swiss Unihockey
die Seite um, müssen diese Dateien angepasst werden. **Jede neue Saison** haben die Ligaseiten neue Nummern:
`LEAGUE_IDS` in `Feed.java` anpassen. Favoriten und Videoliste liegen nur auf dem Chromecast.

**Testen:** Jeder Push auf einen anderen Branch als `main` startet die App in einem Emulator (`test/`).

**Kacheln ändern:** `kacheln.json` auf GitHub bearbeiten (nur https-Adressen, erscheinen unter «Mehr»).
Die App lädt die Datei beim Öffnen des Startbildschirms. GitHub braucht dafür einige Minuten.

**Alles andere ändern:** Code auf GitHub bearbeiten. GitHub baut daraus ein Release, und die App
installiert es selbst, sobald ihr Startbildschirm offen ist (Prüfung höchstens alle 30 Minuten).
Dafür muss das Secret `KEYSTORE_B64` hinterlegt sein.

## 1. App bauen (eine Variante genügt)

**Android Studio:** Ordner öffnen, Sync abwarten, dann Build > Build APK(s).
Die Datei liegt danach unter `app/build/outputs/apk/debug/app-debug.apk`.

**GitHub:** Bei jedem Push wird die App unter «Actions» gebaut. Den neusten Lauf öffnen,
«UnihockeyTV» herunterladen und entpacken.

Ohne das Secret `KEYSTORE_B64` hat jeder Build eine andere Signatur. Vor einem Update dann zuerst
`adb uninstall ch.floorba11.unihockeytv`. Vor Teil 3 das Secret hinterlegen, weil sich eine
gesperrte App nicht deinstallieren lässt.

## 2. Installieren und testen (nichts wird gelöscht)

1. Am PC die «SDK Platform-Tools» von developer.android.com installieren (enthält `adb`).
2. Chromecast: Einstellungen > System > Info, siebenmal auf «Android TV OS-Build» drücken.
3. Einstellungen > System > Entwickleroptionen: «Debugging über WLAN» einschalten und öffnen,
   dann «Gerät über Kopplungscode koppeln».
4. Am PC, mit den am Fernseher angezeigten Adressen (Kopplung und Verbindung haben verschiedene Ports):

       adb pair IP:KOPPLUNGSPORT
       adb connect IP:PORT
       adb install -r app-debug.apk

5. «Unihockey TV» öffnen, anmelden und auf beiden Seiten ein Video im Vollbild testen.

Webseiten: Steuerkreuz bewegt den Zeiger, OK klickt, am oberen/unteren Rand wird gescrollt,
Zurück verlässt Vollbild und Seite.

## 3. Chromecast sperren (Kiosk)

Android erlaubt die Sperre nur, wenn kein Google-Konto auf dem Gerät ist.

1. Chromecast auf Werkseinstellungen zurücksetzen. ACHTUNG: löscht Apps, Konto und WLAN.
   Die Fernbedienung muss funktionieren, sie wird danach neu gekoppelt.
2. Ohne Google-Konto einrichten («Einfacher Fernseher» / «Basic TV»), nur WLAN verbinden.
3. Teil 2, Schritte 2 bis 4 wiederholen.
4. Sperren und starten:

       adb shell dpm set-device-owner ch.floorba11.unihockeytv/.AdminReceiver
       adb shell am force-stop ch.floorba11.unihockeytv
       adb shell am start -n ch.floorba11.unihockeytv/.MainActivity

5. Chromecast aus- und einstecken: Er sollte direkt in Unihockey TV starten.

**Neues WLAN:** Kachel «WLAN» auf dem Startbildschirm.
**Rückgängig:** Kachel «Kiosk beenden». Danach ist der Chromecast wieder normal benutzbar.
