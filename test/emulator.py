"""Startet die App im Emulator, steuert sie wie mit der Fernbedienung und speichert Bilder in out/."""
import base64, io, json, os, re, subprocess, sys, time, urllib.request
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
    # Startbildschirm mit echten Spielen
    sh(f"am start -n {PKG}/.MainActivity"); time.sleep(4); shot("1-laden")
    time.sleep(22)
    print("INFO: Feed", js("""(()=>{const e=document.querySelector('[aria-label="Livestream"]');
        const k=x=>x?Object.keys(x).join():'-';
        return JSON.stringify({url:location.href,sicht:document.visibilityState,groesse:[innerWidth,innerHeight],
        titel:document.title,karte:!!e,k:k(e),main:document.querySelectorAll('main *').length,text:document.body.innerText.slice(0,200)})})()"""))
    print("INFO: Knoepfe", js("[...document.querySelectorAll('button,[role=button]')].map(b=>b.textContent.trim()).filter(t=>t&&t.length<40).join(' | ')"))
    print("INFO: Skript", str(js(open("app/src/main/assets/spiele.js").read()))[:600], flush=True)
    time.sleep(26); key("DPAD_DOWN", "DPAD_UP", "DPAD_LEFT"); shot("2-spiele")
    games = json.loads(re.sub("&quot;", '"', re.search(r'name="spiele">(.*?)</string>',
            sh(f"run-as {PKG} cat shared_prefs/MainActivity.xml") + '<x name="spiele">[]</string>')[1]))
    check("Spiele gefunden", len(games) > 0, len(games))
    note("spiele", json.dumps(games)[:4000])
    key("DPAD_RIGHT", "DPAD_RIGHT", "DPAD_RIGHT"); shot("3-rechts")
    # Ohne Anmeldung muss die Webseite mit Hinweis erscheinen
    key("DPAD_CENTER"); time.sleep(3); shot("4-start"); time.sleep(14); shot("5-anmelden")
    print("INFO: Sprache", js("document.documentElement.lang") if games else "",
          games and js("[...document.querySelectorAll('button')].map(b=>b.textContent.trim()).filter(Boolean).join(' | ')"))
    key("BACK"); time.sleep(2); shot("6-zurueck")
    # Nachgebaute Spielseite: Vorschaubild anklicken, Video im Vollbild, Fernbedienung
    sh(f"am start -n {PKG}/.WebActivity --es url http://localhost:8000/spiel.html --ez video true")
    time.sleep(10); shot("7-video")
    state = "(()=>{const v=document.querySelector('video');if(!v)return null;const r=v.getBoundingClientRect();" \
            "return [v.paused,Math.round(v.currentTime),r.width==innerWidth&&r.height==innerHeight&&r.x==0&&r.y==0]})()"
    a = js(state, "spiel.html"); check("Video laeuft im Vollbild", a and not a[0] and a[2], a)
    key("DPAD_CENTER"); a = js(state, "spiel.html"); check("OK haelt an", a and a[0], a); shot("8-pause")
    key("DPAD_RIGHT", "DPAD_RIGHT"); b = js(state, "spiel.html")
    check("Rechts spult vor", b and a and 18 <= b[1] - a[1] <= 22, b)
    key("DPAD_LEFT"); c = js(state, "spiel.html"); check("Links spult zurueck", c and b and c[1] < b[1], c)
    key("DPAD_CENTER"); a = js(state, "spiel.html"); check("OK spielt weiter", a and not a[0], a)
    key("DPAD_UP"); time.sleep(1); shot("9-webseite")
    check("Webseite wieder normal", js("!document.documentElement.hasAttribute('data-tv')", "spiel.html"))
finally:
    server.terminate()
    log = adb("logcat", "-d", "-t", "8000").decode(errors="replace").splitlines()
    note("logcat", "\n".join(l for l in log if re.search("UnihockeyTV|chromium|AndroidRuntime", l))[-9000:])
if failed:
    sys.exit("Fehlgeschlagen: " + ", ".join(failed))
