"""Startet die App im Emulator, steuert sie wie mit der Fernbedienung und speichert Bilder in out/."""
import base64, collections, html, io, json, os, re, subprocess, sys, time, urllib.request
import websocket
from PIL import Image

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
    page = next(p for p in pages if p["type"] == "page" and url_part in p["url"])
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


failed = []
sh("wm size 1920x1080"); sh("wm density 320")
sh("settings put system accelerometer_rotation 0")
adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
sh(f"cmd locale set-app-locales {PKG} --locales de-CH")
adb("reverse", "tcp:8000", "tcp:8000")
server = subprocess.Popen(["python3", "test/server.py"],
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
try:
    # Startbildschirm mit der echten Mediathek
    sh(f"am start -n {PKG}/.MainActivity"); time.sleep(6); shot("1-laden")
    media = []
    for _ in range(18):
        time.sleep(6)
        prefs = sh(f"run-as {PKG} cat shared_prefs/MainActivity.xml")
        m = re.search(r'name="medien">(.*?)</string>', prefs)
        media = json.loads(html.unescape(m[1])) if m else []
        kinds = collections.Counter(i["art"] for i in media)
        print("INFO: geladen", dict(kinds), flush=True)
        if kinds["wiederholung"]:
            break
    check("Highlights geladen", kinds["highlight"] >= 40, kinds["highlight"])
    check("Kommende Livestreams geladen", kinds["geplant"] >= 8, kinds["geplant"])
    odd = [i for i in media if i["art"] == "highlight" and not (i["bild"] and i["medium"])]
    check("Highlights mit Bild und Nummer", len(odd) < 5, [(i["spiel"], i["medium"], i["bild"]) for i in odd][:5])
    print("INFO: Bildnamen", collections.Counter(re.sub("[0-9a-f-]{20,}|[0-9]+", "#", i["bild"].rsplit("/", 1)[-1]) for i in media if i["art"] == "highlight"))
    print("INFO: Ligen", sorted({i["liga"] for i in media}), flush=True)
    time.sleep(2); shot("2-start")
    key("DPAD_DOWN", wait=2); shot("3-live")
    key("DPAD_DOWN", "DPAD_RIGHT", "DPAD_RIGHT", wait=2); shot("4-highlights")
    # Ligen
    key("BACK", "DPAD_RIGHT", "DPAD_DOWN", "DPAD_RIGHT", "DPAD_CENTER", wait=2); shot("5-ligen")
    # Favoriten: ersten Verein waehlen
    key("BACK", "DPAD_RIGHT", "DPAD_DOWN", "DPAD_CENTER", wait=2); shot("6-favoriten")
    check("Favorit gespeichert", 'name="favoriten"' in sh(f"run-as {PKG} cat shared_prefs/MainActivity.xml"))
    # Suche nach «CH»: C ist zwei rechts von A, H fuenf weiter
    key("BACK", "DPAD_RIGHT", "DPAD_DOWN", wait=2)
    key(*["DPAD_LEFT"] * 13, wait=0.3); key(*["DPAD_RIGHT"] * 2, "DPAD_CENTER", *["DPAD_RIGHT"] * 5, "DPAD_CENTER", wait=1)
    time.sleep(2); shot("7-suche")
    key("BACK", "DPAD_RIGHT", wait=2); shot("8-mehr")
    # Highlight oeffnen; ohne Anmeldung muss die Webseite mit Hinweis erscheinen
    key("BACK", "DPAD_DOWN", "DPAD_DOWN", "DPAD_CENTER", wait=2); time.sleep(14)
    info("Highlightseite", "location.pathname")
    key("BACK", wait=3); shot("9-zurueck")
    # Nachgebaute Spielseite: Vorschaubild anklicken, Video im Vollbild, Fernbedienung
    sh(f"am start -n {PKG}/.WebActivity --es url http://localhost:8000/spiel.html --es video livestreams/")
    time.sleep(10); shot("10-video")
    state = "(()=>{const v=document.querySelector('video');if(!v)return null;const r=v.getBoundingClientRect();" \
            "return [v.paused,Math.round(v.currentTime),r.width==innerWidth&&r.height==innerHeight&&r.x==0&&r.y==0]})()"
    a = js(state, "spiel.html"); check("Video laeuft im Vollbild", a and not a[0] and a[2], a)
    key("DPAD_CENTER"); a = js(state, "spiel.html"); check("OK haelt an", a and a[0], a); shot("11-pause")
    key("DPAD_RIGHT", "DPAD_RIGHT"); b = js(state, "spiel.html")
    check("Rechts spult vor", b and a and 18 <= b[1] - a[1] <= 22, b)
    key("DPAD_LEFT"); c = js(state, "spiel.html"); check("Links spult zurueck", c and b and c[1] < b[1], c)
    key("DPAD_CENTER"); a = js(state, "spiel.html"); check("OK spielt weiter", a and not a[0], a)
    key("DPAD_UP"); time.sleep(1); shot("12-webseite")
    check("Webseite wieder normal", js("!document.documentElement.hasAttribute('data-tv')", "spiel.html"))
finally:
    server.terminate()
    log = adb("logcat", "-d", "-t", "8000").decode(errors="replace").splitlines()
    note("logcat", "\n".join(l for l in log if re.search("UnihockeyTV|chromium|AndroidRuntime", l))[-9000:])
if failed:
    sys.exit("Fehlgeschlagen: " + ", ".join(failed))
