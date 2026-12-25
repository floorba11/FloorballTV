"""Startet die App im Emulator, steuert sie wie mit der Fernbedienung und speichert Bilder in out/."""
import base64, collections, html, io, json, os, re, subprocess, sys, time, urllib.request
import websocket
from PIL import Image, ImageChops

PKG = "ch.floorba11.unihockeytv"
os.makedirs("out", exist_ok=True)


def adb(*a):
    try:
        return subprocess.run(["adb", *a], capture_output=True, timeout=60).stdout
    except subprocess.TimeoutExpired:
        sys.exit("Emulator antwortet nicht: adb " + " ".join(a)[:80])


def sh(cmd):
    return adb("shell", cmd).decode(errors="replace")


def shot(name):
    """Verkleinertes Bild, auch im Protokoll (Zeile BILD), damit man es ohne Download ansehen kann."""
    img = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("RGB")
    img.save(f"out/{name}.png")
    img.thumbnail((960, 960))
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=55)
    print(f"BILD {name} {base64.b64encode(buf.getvalue()).decode()}", flush=True)


def note(name, text):
    print(f"TEXT {name} {json.dumps(str(text))}", flush=True)


def js(code, url_part=""):
    """Fuehrt JavaScript in der WebView der App aus (nur Debug-Build)."""
    sock = re.findall(r"@(webview_devtools_remote_\d+)", sh("cat /proc/net/unix"))
    adb("forward", "tcp:9222", "localabstract:" + sock[-1])
    pages = json.load(urllib.request.urlopen("http://127.0.0.1:9222/json"))
    page = next(p for p in pages if p["type"] == "page" and url_part in p["url"] + " " + p.get("title", ""))
    ws = websocket.create_connection(page["webSocketDebuggerUrl"], suppress_origin=True, timeout=30)
    ws.send(json.dumps({"id": 1, "method": "Runtime.evaluate",
                        "params": {"expression": code, "returnByValue": True, "awaitPromise": True}}))
    while True:
        m = json.loads(ws.recv())
        if m.get("id") == 1:
            ws.close()
            r = m["result"]
            return r["result"].get("value", r)


def info(name, code):
    try:
        print("INFO:", name, js(code), flush=True)
    except (IndexError, StopIteration, OSError) as e:
        print("INFO:", name, "keine Webseite offen", type(e).__name__, flush=True)


def key(*names, wait=1):
    for n in names:
        sh("input keyevent KEYCODE_" + n)
        time.sleep(wait)


def check(name, ok, info=""):
    print(f"PRUEF {'ok ' if ok else 'FEHLT'} {name} {info}", flush=True)
    failed.append(name) if not ok else None


def texts():
    """Alle sichtbaren Texte der App."""
    sh("rm -f /sdcard/ui.xml")
    for _ in range(4): # klappt nicht, solange sich auf dem Bildschirm etwas bewegt
        if "dumped" in sh("uiautomator dump /sdcard/ui.xml"): break
    return html.unescape(" | ".join(re.findall(r'text="([^"]+)"', sh("cat /sdcard/ui.xml"))))


def bright():
    """Zeigt der Bildschirm wirklich ein Bild? Anteil heller Punkte."""
    img = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("L").resize((96, 54))
    return round(sum(p > 60 for p in img.getdata()) / (96 * 54), 2)


def halves():
    """Wie bright(), fuer die linke und die rechte Haelfte."""
    img = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("L").resize((96, 54))
    return [round(sum(p > 60 for p in img.crop((x, 0, x + 48, 54)).getdata()) / (48 * 54), 3) for x in (0, 48)]


def screen():
    return Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("RGB").resize((480, 270))


def motion():
    """Anteil der Bildpunkte, die sich in zwei Sekunden aendern, links und rechts."""
    a = screen(); time.sleep(2); d = ImageChops.difference(a, screen()).convert("L")
    return [round(sum(p > 40 for p in d.crop((x, 0, x + 240, 270)).getdata()) / (240 * 270), 4) for x in (0, 240)]


def unterschieben(spiele):
    """Der App erfundene Spiele als gespeicherte Mediathek geben."""
    open("prefs.xml", "w").write("<map><string name=\"medien\">" + html.escape(json.dumps(spiele)) + "</string></map>")
    adb("push", "prefs.xml", "/data/local/tmp/prefs.xml")
    sh(f"am force-stop {PKG}; chmod 644 /data/local/tmp/prefs.xml; run-as {PKG} mkdir -p shared_prefs;"
       f" run-as {PKG} cp /data/local/tmp/prefs.xml shared_prefs/MainActivity.xml")


def laufend(nr, heim, minute, laeuft, now, **mehr):
    """Laufendes Spiel, dessen Livestream vom Testserver kommt."""
    return dict(spiel=nr, medium=0, live=False, liga="L-UPL Männer", zeit=now - 3600_000, heim=heim, gast="Gast", heimLogo="", gastLogo="",
                heimTore="3", gastTore="2", bild="", stream=True, art="geplant", status=2, uhr=minute * 60, uhrMax=3600, uhrLaeuft=laeuft,
                uhrZeit=now, adresse="http://localhost:8000/spiel.html?daten=hls/video.m3u8") | mehr


def bundesliga():
    """Spielplan, Seite «Heute live» und YouTube, alles mit den echten Seiten."""
    adb("logcat", "-c")
    sh(f"am start -n {PKG}/.MainActivity")
    log = ""
    for _ in range(85): # kommt erst nach den Seiten von Swiss Unihockey und IFF
        time.sleep(4)
        log = adb("logcat", "-d", "-s", "UnihockeyTV").decode(errors="replace")
        if "Bundesliga: " in log: break
    m = re.search(r'name="medien">(.*?)</string>', sh(f"run-as {PKG} cat shared_prefs/MainActivity.xml"))
    media = [i for i in json.loads(html.unescape(m[1])) if i.get("de")] if m else []
    kinds = collections.Counter((i["liga"], i["art"]) for i in media)
    print("INFO: Bundesliga", dict(kinds), re.findall(r"Bundesliga: .*", log)[:3], flush=True)
    for liga in ("Bundesliga Männer", "Bundesliga Frauen"):
        check("Spielplan " + liga, kinds[liga, "geplant"] >= 10, kinds[liga, "geplant"])
    check("Alle Teams der Bundesliga mit Logo", all(i["heimLogo"] and i["gastLogo"] for i in media if i["liga"].startswith("Bundesliga")))
    vod = [i for i in media if i["art"] == "wiederholung"]
    print("INFO: Aufzeichnungen", [(i["liga"], i["heim"], i["gast"], i["heimTore"], i["gastTore"], i["link"], time.strftime("%d.%m. %H:%M", time.localtime(i["zeit"] / 1000))) for i in vod][:4], flush=True)
    check("Heute live gelesen", "Bundesliga: " in log)
    time.sleep(3); key("DPAD_DOWN", "BACK", *["DPAD_RIGHT"] * 4, wait=1); time.sleep(8); shot("30-bundesliga"); t = texts()
    check("Reiter Bundesliga", "DE" in t and "gratis auf YouTube" in t, t[:300])
    key("DPAD_DOWN", "DPAD_DOWN", wait=2); time.sleep(2); shot("31-aufzeichnungen")
    # YouTube sperrt die Server von GitHub oft («Ich bin kein Roboter»), darum nur ein Hinweis statt eines Fehlers.
    # Das zweite Video ist das Beispiel aus der Anleitung von YouTube: Scheitert auch das, liegt es am Server.
    for name, link in (("Spiel", vod[0]["link"] if vod else "https://www.youtube.com/watch?v=-lnnhHgtkQU"), ("Beispiel", "https://www.youtube.com/watch?v=M7lc1UVf-VE")):
        adb("logcat", "-c")
        sh(f"am start -n {PKG}/.VideoActivity --ez youtube true --es link '{link}' --es url https://saisonmanager.de/live --es title YouTube-Test")
        time.sleep(20); shot("32-youtube-" + name)
        log = adb("logcat", "-d", "-s", "UnihockeyTV").decode(errors="replace")
        print("INFO: YouTube", name, [l.split("UnihockeyTV: ")[-1] for l in log.splitlines() if "UnihockeyTV" in l][-5:], flush=True)
        key("BACK", wait=2)
    # Ablauf mit nachgebautem YouTube-Player
    adb("logcat", "-c")
    sh(f"am start -n {PKG}/.VideoActivity --ez youtube true --es link 'https://www.youtube.com/watch?v=TESTVIDEO01' --es api http://localhost:8000/youtube.js --es title YouTube-Test")
    time.sleep(12); shot("34-youtube-nachbau"); b = bright()
    log = adb("logcat", "-d", "-s", "UnihockeyTV").decode(errors="replace")
    check("YouTube-Ablauf", "Erstes Bild: YouTube" in log and b > 0.5, b)
    zeit = "[player.getPlayerState(), Math.round(player.getCurrentTime()), player.isMuted()]"
    key("DPAD_CENTER", wait=1); a = js(zeit, "YouTube-Player"); check("YouTube anhalten", a[0] == 2, a)
    key("DPAD_RIGHT", wait=1); c = js(zeit, "YouTube-Player"); check("YouTube spulen", c[1] - a[1] == 10 and not c[2], (a, c))
    key("BACK", wait=1)


def handy():
    """Bedienung vom Handy: Seite, Schutz durch den Code, Spiel starten, daneben zeigen, beenden."""
    now = int(time.time() * 1000)
    unterschieben([laufend(1, "Laufend", 34, True, now), laufend(2, "Zweites", 12, True, now)])
    sh(f"am start -n {PKG}/.MainActivity"); time.sleep(12)
    code = re.search(r'name="handyCode">(\w+)<', sh(f"run-as {PKG} cat shared_prefs/MainActivity.xml"))[1]
    adb("forward", "tcp:8099", "tcp:8099")

    def ask(path, method="GET", secret=code):
        try:
            with urllib.request.urlopen(urllib.request.Request(f"http://127.0.0.1:8099/{secret}{path}", method=method), timeout=10) as r:
                return r.read().decode()
        except urllib.error.HTTPError as e:
            return e.code
    check("Handy-Seite", "Auf dem Fernseher zeigen" in ask(""))
    check("Falscher Code wird abgewiesen", ask("/spiele", secret="falsch") == 404 and ask("/zeigen", "POST", "falsch") == 404)
    games = json.loads(ask("/spiele")); live = [g for g in games if g["art"] == "live"]
    check("Spiele auf dem Handy", len(live) >= 2, [(g["heim"], g["marke"], g["stand"]) for g in live])
    check("GET loest nichts aus", ask("/zeigen?spiel=" + live[0]["id"]) == 404)
    key("DPAD_DOWN", "BACK", *["DPAD_RIGHT"] * 7, "DPAD_DOWN", wait=1); t = texts(); shot("40-handy-mehr")
    check("Kachel Handy", "Mit dem Handy bedienen" in t, t[-300:])
    row = t.split("Webseiten und Einstellungen")[-1].split(" | ")
    key(*["DPAD_RIGHT"] * max(0, row.index("Mit dem Handy bedienen") - 1), "DPAD_CENTER", wait=1); time.sleep(1); shot("41-qr"); t = texts()
    check("Adresse und QR-Code", code in t, t[:400])
    key("BACK")
    ask("/zeigen?spiel=" + live[0]["id"], "POST"); time.sleep(14); shot("42-vom-handy")
    now = json.loads(ask("/jetzt")); check("Spiel vom Handy gestartet", len(now.get("titel", [])) == 1 and now["laeuft"], now)
    ask("/pause", "POST"); time.sleep(1); now = json.loads(ask("/jetzt")); check("Pause vom Handy", now["laeuft"] is False, now)
    ask("/pause", "POST"); ask("/daneben?spiel=" + live[1]["id"], "POST"); time.sleep(12); shot("43-daneben")
    now = json.loads(ask("/jetzt")); check("Zweites Spiel daneben", len(now.get("titel", [])) == 2, now)
    before = now.get("ton"); ask("/ton", "POST"); time.sleep(1); now = json.loads(ask("/jetzt")); check("Ton vom Handy", now.get("ton") != before, now)
    ask("/schliessen", "POST"); time.sleep(2); now = json.loads(ask("/jetzt")); check("Beenden vom Handy", now["da"] and not now["video"], now)


def mediathek():
    """Startbildschirm mit der echten Mediathek, Reiter, Favoriten, Suche."""
    # Startbildschirm mit der echten Mediathek
    sh(f"am start -n {PKG}/.MainActivity"); time.sleep(6); shot("1-laden")
    media, start = [], time.time()
    kinds = collections.Counter()
    while time.time() - start < 240 and (not kinds["wiederholung"] or not any(i["art"] == "wiederholung" and not i.get("iff") and not i.get("de") for i in media)):
        time.sleep(3)
        prefs = sh(f"run-as {PKG} cat shared_prefs/MainActivity.xml")
        m = re.search(r'name="medien">(.*?)</string>', prefs)
        media = json.loads(html.unescape(m[1])) if m else []
        kinds = collections.Counter(i["art"] for i in media)
        print("INFO: geladen", round(time.time() - start + 6), "s", dict(kinds), flush=True)
    def kurz(i):
        name = i["liga"].replace("Lidl Unihockey Prime League Women", "L-UPL Frauen")
        return name.replace("Lidl Unihockey Prime League Men", "L-UPL Männer").replace("Nationalliga B", "NLB")

    TOP = ["L-UPL Männer", "L-UPL Frauen", "NLB Männer", "NLB Frauen"]
    welt = collections.Counter((i["liga"], i["art"]) for i in media if i.get("iff"))
    print("INFO: IFF", dict(welt), flush=True)
    check("IFF Highlights und Wiederholungen der WM", welt["WM Männer 2026", "highlight"] >= 8 and welt["WM Männer 2026", "wiederholung"] >= 8)
    check("IFF kommende Spiele", welt["Champions Cup 2027", "geplant"] >= 2)
    media = [i for i in media if not i.get("iff") and not i.get("de")]
    top = collections.Counter((kurz(i), i["art"], i.get("stream")) for i in media if kurz(i) in TOP)
    for k, v in sorted(top.items(), key=str):
        print("INFO: oberste Ligen", k, v)
    for liga in TOP:
        check("Naechste Spiele " + liga, any(k[0] == liga and k[1] == "geplant" for k in top))
        n = sum(v for k, v in top.items() if k[0] == liga and k[1] == "highlight")
        check("Highlights " + liga, n >= 8, n)
    check("Jedes Video hat eine Liga", all(i["liga"] for i in media))
    check("Andere Ligen fuer die Suche", any(kurz(i) not in TOP for i in media))
    odd = [i for i in media if i["art"] == "highlight" and not (i["bild"] and i["medium"])]
    check("Highlights mit Bild und Nummer", len(odd) < 5, [(i["spiel"], i["medium"], i["bild"]) for i in odd][:5])
    print("INFO: Bildnamen", collections.Counter(re.sub("[0-9a-f-]{20,}|[0-9]+", "#", i["bild"].rsplit("/", 1)[-1]) for i in media if i["art"] == "highlight"))
    print("INFO: Ligen", sorted({i["liga"] for i in media}), flush=True)
    time.sleep(2); shot("2-start")
    key("DPAD_DOWN", wait=2); shot("3-live")
    key("DPAD_DOWN", "DPAD_RIGHT", "DPAD_RIGHT", wait=2); shot("4-highlights")
    # Programm
    key("BACK", "DPAD_RIGHT", wait=2); shot("4b-programm"); t = texts(); print("INFO: Programm", t[:700], flush=True)
    check("Programm nach Tagen", len(re.findall(r"(?:Montag|Dienstag|Mittwoch|Donnerstag|Freitag|Samstag|Sonntag), \d+\. \w+|Heute|Morgen", t)) >= 1, t[:300])
    key("DPAD_DOWN", "DPAD_DOWN", "DPAD_DOWN", wait=1.5); shot("4c-programm")
    # Ligen
    key("BACK", "DPAD_RIGHT", "DPAD_DOWN", "DPAD_RIGHT", "DPAD_CENTER", wait=2); shot("5-ligen")
    # Teamseite ueber das Menue eines Spiels
    key("BACK", "DPAD_LEFT", "DPAD_LEFT", "DPAD_LEFT", "DPAD_DOWN", "DPAD_CENTER", wait=1.5); time.sleep(1); shot("5d-menue"); t = texts()
    check("Menue mit Teamseite", "Teamseite" in t, t[:300])
    key("DPAD_CENTER", wait=2); shot("5e-team"); t = texts()
    check("Teamseite", "Team merken" in t and "Nächste Spiele" in t, t[:500])
    key("DPAD_DOWN", "DPAD_DOWN", wait=2); shot("5f-team-highlights")
    key("BACK", "DPAD_RIGHT", "DPAD_RIGHT", "DPAD_DOWN", wait=1.5)
    # Favoriten: ersten Verein waehlen
    key("BACK", "DPAD_RIGHT", wait=2); shot("5b-iff"); t = texts()
    check("IFF gekennzeichnet", "| IFF | Nokian" in t and "MIT PASS" in t, t[:400])
    key("DPAD_DOWN", wait=2); key("DPAD_DOWN", "DPAD_DOWN", wait=2); shot("5c-iff-spiele")
    key("BACK", "DPAD_RIGHT", "DPAD_RIGHT", "DPAD_DOWN", "DPAD_CENTER", wait=2); shot("6-favoriten")
    check("Favorit gespeichert", 'name="favoriten"' in sh(f"run-as {PKG} cat shared_prefs/MainActivity.xml"))
    # Suche nach «CH»: C ist zwei rechts von A, H fuenf weiter
    key("BACK", "DPAD_RIGHT", "DPAD_DOWN", wait=2)
    key(*["DPAD_LEFT"] * 13, wait=0.3); key(*["DPAD_RIGHT"] * 2, "DPAD_CENTER", *["DPAD_RIGHT"] * 5, "DPAD_CENTER", wait=1)
    time.sleep(2); shot("7-suche")
    key("BACK", "DPAD_RIGHT", wait=2); shot("8-mehr")
    # Highlight oeffnen; ohne Anmeldung muss die Webseite mit Hinweis erscheinen
    key("BACK", "DPAD_DOWN", "DPAD_DOWN", "DPAD_CENTER", wait=2); time.sleep(22)
    info("Highlightseite", "location.pathname")
    key("BACK", wait=3); shot("9-zurueck")


def livescore():
    """Ein echtes, beendetes Spiel und drei erfundene laufende Spiele unterschieben."""
    now = int(time.time() * 1000)

    def spiel(nr, heim, minute, ende, laeuft, stream, **mehr):
        return dict(spiel=nr, medium=0, live=False, liga="L-UPL Männer", zeit=now - 3600_000, heim=heim, gast="Gast " + str(nr % 1000),
                    heimLogo="", gastLogo="", heimTore="3", gastTore="2", bild="", stream=stream, art="geplant", status=2,
                    uhr=minute * 60, uhrMax=ende * 60, uhrLaeuft=laeuft, uhrZeit=now) | mehr

    def iff(nr, heim, zustand):
        return spiel(nr, heim, 0, 0, False, True, liga="WM Männer 2026", iff=True, zeit=now + 7200_000 + nr % 10, status=1,
                     heimTore="", gastTore="", **{"pass": zustand, "passZeit": now})

    fake = [spiel(110138, "Beendet", 0, 0, False, True), spiel(999000001, "Pausierend", 20, 60, False, True),
            spiel(999000002, "Laufend", 34, 60, True, True), spiel(999000003, "Streamlos", 10, 60, True, False),
            iff(999000004, "Sweden", "da"), iff(999000005, "Switzerland", "noetig"), iff(999000006, "Latvia", "gratis"), iff(999000007, "Finland", "")]
    unterschieben(fake)

    adb("logcat", "-c")
    sh(f"am start -n {PKG}/.MainActivity"); time.sleep(12); shot("15-livescore")
    t = texts(); print("INFO: Karten", t[:900], flush=True)
    check("Minute und Resultat", re.search(r"LIVE  3[45]'", t) and "3:2" in t)
    check("Pause angezeigt", "PAUSE NACH 1. DRITTEL" in t)
    check("Spiel ohne Stream", re.search(r"LÄUFT  1[01]'", t))
    reihe = t[t.find("Live und demnächst"):] # oben wechselt das grosse Bild von Spiel zu Spiel
    check("Laufendes vor Pause", 0 <= reihe.find("Laufend –") < reihe.find("Pausierend –"))
    for _ in range(17):
        log = adb("logcat", "-d", "-s", "UnihockeyTV").decode(errors="replace")
        if "Spielstand 110138" in log: break
        time.sleep(3)
    check("Spielstand von der echten Spielseite", re.search(r'Spielstand 110138: .*"heimTore":"7","gastTore":"9","status":3', log), log[-300:])
    time.sleep(2); t = texts()
    check("Beendetes Spiel verschwindet", "Beendet –" not in t and "Laufend –" in t, t[:200])
    key("DPAD_DOWN", "DPAD_RIGHT", "DPAD_CENTER", wait=1.5); t = texts(); shot("16-pause-frage")
    check("Frage bei Pause", "gerade Pause" in t, t[:200])
    key("BACK", "BACK", "DPAD_RIGHT", "DPAD_RIGHT", "DPAD_RIGHT", wait=1.5); t = texts(); shot("17-paesse")
    check("Paesse gekennzeichnet", all(x in t for x in ["PASS ✓", "PASS NÖTIG", "GRATIS", "Schweden", "IFF"]), t[:500])


def player():
    """Eigener Player: Adresse aus der Spielseite, dann MP4, HLS und laufender Livestream."""
    def stand():
        """Letzte Zeitanzeige des Players: Zustand und Sekunden."""
        m = re.findall(r"Stand: (\S+)(?:\s+(\d+):(\d\d) /)?", adb("logcat", "-d", "-s", "UnihockeyTV").decode(errors="replace"))
        return (m[-1][0], int(m[-1][1] or 0) * 60 + int(m[-1][2] or 0)) if m else None

    def native(source, medium, wait=9):
        adb("logcat", "-c")
        sh(f"am start -n {PKG}/.VideoActivity --es url 'http://localhost:8000/spiel.html?daten={source}' --ei medium {medium}"
           " --es video thumbnailforvideoid_1.jpg --es title 'Heim – Gast'".replace(" – ", "-"))
        time.sleep(wait)
        log = adb("logcat", "-d", "-s", "UnihockeyTV").decode(errors="replace")
        print("INFO:", source, [l.split("UnihockeyTV: ")[-1] for l in log.splitlines() if "UnihockeyTV" in l][-5:], flush=True)
        return "Erstes Bild" in log

    now = int(time.time() * 1000)
    unterschieben([laufend(999000011, "Zweites", 34, True, now, heimTore="4", gastTore="1"),
                   laufend(999000012, "Pausierend", 20, False, now)])
    ok = native("video.mp4", 7); shot("20-player"); b = bright()
    check("Eigener Player zeigt das Video", ok and b > 0.5, b)
    key("DPAD_CENTER", wait=2); a = stand(); check("Player: OK haelt an", a and a[0] == "Pause", a); shot("21-player-pause")
    key("DPAD_RIGHT", "DPAD_RIGHT", wait=2); c = stand(); check("Player: rechts spult vor", a and c and c[1] - a[1] == 20, c)
    key("DPAD_LEFT", wait=2); d = stand(); check("Player: links spult zurueck", d and c[1] - d[1] == 10, d)
    key("DPAD_CENTER", wait=2); a = stand(); check("Player: OK spielt weiter", a and a[0] == "Läuft", a)
    # Andere laufende Spiele: umschalten und zwei nebeneinander
    key("DPAD_DOWN", wait=2); t = texts(); shot("24-umschalten")
    check("Leiste zeigt die laufenden Spiele", "Andere Spiele" in t and re.search(r"LIVE  3\d'", t) and "4:1" in t and "PAUSE NACH 1" in t, t[:400])
    check("Laufendes vor Pause", 0 <= t.find("Zweites –") < t.find("Pausierend –"))
    blau = sum(all(abs(p - q) < 9 for p, q in zip(pixel, (16, 48, 80))) for pixel in screen().getdata()) / (480 * 270)
    check("Werbung der verdeckten Seite bleibt unsichtbar", blau < 0.03, round(blau, 3))
    key("DPAD_UP", wait=1); time.sleep(12); shot("25-nebeneinander"); b = halves()
    check("Zwei Videos nebeneinander", min(b) > 0.35, b)
    c = motion(); check("Beide Videos laufen", min(c) > 0.002, c)
    key("DPAD_RIGHT", wait=1.5); t = texts(); shot("26-ton-rechts"); check("Ton wechseln", re.search(r"🔊 Zweites", t), t[:200])
    key("DPAD_CENTER", wait=3); t = texts(); shot("27-gross"); b = bright()
    check("Gewaehltes Spiel gross", "Zweites" in t and "Heim-Gast" not in t and b > 0.5, (b, t[:200]))
    key("DPAD_DOWN", "DPAD_CENTER", wait=2); time.sleep(8); t = texts(); shot("28-umgeschaltet")
    check("Umschalten auf ein anderes Spiel", ".VideoActivity" in sh("dumpsys activity activities | grep -i resumedactivity") and bright() > 0.5, t[:200])
    key("BACK", wait=2)
    ok = native("hls/video.m3u8", 7); b = bright(); check("Eigener Player mit HLS", ok and b > 0.5, b)
    key("BACK", wait=2)
    ok = native("hls/video.m3u8", 0); b = bright(); shot("22-player-live"); check("Eigener Player mit Livestream", ok and b > 0.5, b)
    key("BACK", wait=2)
    native("gibtesnicht.mp4", 7, 16); b = bright(); shot("23-rueckfall")
    check("Defekte Adresse: Webseite uebernimmt im Vollbild", js("!!document.fullscreenElement", "spiel.html") and b > 0.5, b)


def webseite():
    """Rueckfall: nachgebaute Spielseite im Vollbild der Webseite, Fernbedienung."""
    def play(url, marker):
        sh(f"am start -n {PKG}/.WebActivity --es url 'http://localhost:8000/{url}' --es video {marker} --es title Test")
        time.sleep(10)

    state = "(()=>{const v=document.querySelector('#oben video');if(!v)return null;" \
            "return [v.paused,Math.round(v.currentTime),!!document.fullscreenElement,v.muted,window.falsch||0,[...document.querySelectorAll('video')].filter(v=>!v.paused&&!v.muted).length]})()"
    play("spiel.html", "thumbnailforvideoid_1.jpg"); shot("10-video")
    a = js(state, "spiel.html"); check("Video laeuft im Vollbild mit Ton", a and a[0] is False and a[2:] == [True, False, 0, 1], a)
    check("Nur ein Video laeuft mit Ton und es ist das richtige", js("document.fullscreenElement.querySelector('video.spiel') !== null", "spiel.html"))
    b = bright(); check("Bild sichtbar", b > 0.5, b)
    key("DPAD_CENTER"); a = js(state, "spiel.html"); check("OK haelt an", a and a[0], a); shot("11-pause")
    key("DPAD_RIGHT", "DPAD_RIGHT"); b = js(state, "spiel.html")
    check("Rechts spult vor", b and a and 18 <= b[1] - a[1] <= 22, b)
    key("DPAD_LEFT"); c = js(state, "spiel.html"); check("Links spult zurueck", c and b and c[1] < b[1], c)
    key("DPAD_CENTER"); a = js(state, "spiel.html"); check("OK spielt weiter", a and not a[0], a)
    key("DPAD_DOWN"); time.sleep(1); shot("12-bildart2"); a = js(state, "spiel.html"); b = bright()
    check("Andere Bildart", a and not a[0] and not a[2] and b > 0.5, (a, b))
    key("DPAD_DOWN"); time.sleep(3); a = js(state, "spiel.html"); b = bright()
    check("Zurueck zum Vollbild", a and not a[0] and a[2] and b > 0.5, (a, b))
    key("DPAD_UP"); time.sleep(1); shot("13-webseite")
    check("Webseite wieder normal", js("!document.documentElement.hasAttribute('data-tv') && !document.fullscreenElement", "spiel.html"))
    # Live-Player: Shadow-DOM mit Canvas statt Video
    sh(f"am force-stop {PKG}")
    play("spiel.html?live", "livestreams/"); shot("14-live"); b = bright()
    check("Livestream im Vollbild", js("!!document.fullscreenElement", "spiel.html") and b > 0.5, b)
    key("DPAD_CENTER"); check("Livestream anhalten", js("document.querySelector('vindral-controller').hasAttribute('paused')", "spiel.html"))
    key("BACK"); time.sleep(1)
    check("Zurueck verlaesst das Video", ".WebActivity" not in sh("dumpsys activity activities | grep -i resumedactivity"))

TEILE = {"bundesliga": bundesliga, "handy": handy, "mediathek": mediathek, "livescore": livescore, "player": player, "webseite": webseite}
failed = []
sh("wm size 1920x1080"); sh("wm density 320")
sh("settings put system accelerometer_rotation 0")
adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
sh(f"cmd locale set-app-locales {PKG} --locales de-CH")
adb("reverse", "tcp:8000", "tcp:8000")
server = subprocess.Popen(["python3", "test/server.py"],
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
try:
    for teil in sys.argv[1:] or TEILE:
        TEILE[teil]()
finally:
    server.terminate()
    log = adb("logcat", "-d", "-t", "8000").decode(errors="replace").splitlines()
    note("logcat", "\n".join(l for l in log if re.search("UnihockeyTV|chromium|AndroidRuntime", l))[-9000:])
if failed:
    sys.exit("Fehlgeschlagen: " + ", ".join(failed))
