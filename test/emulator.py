"""Startet die App im Emulator, steuert sie wie mit der Fernbedienung und speichert Bilder in out/."""
import base64, io, json, os, re, subprocess, time, urllib.request
import websocket
from PIL import Image

PKG = "ch.floorba11.unihockeytv"
os.makedirs("out", exist_ok=True)


def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, timeout=90).stdout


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


EXPLORE = r"""
(function(){
  function safe(o,d){ if(o===null||typeof o!=='object')return typeof o==='function'?'fn':o;
    if(o.$$typeof||o instanceof Node)return 'react'; if(d>4)return '...';
    if(Array.isArray(o))return o.slice(0,3).map(x=>safe(x,d+1));
    var r={};Object.keys(o).slice(0,80).forEach(k=>r[k]=safe(o[k],d+1));return r;}
  var out=[];
  document.querySelectorAll('[aria-label="Livestream"]').forEach(function(s){
    var k=Object.keys(s).find(k=>k.startsWith('__reactFiber$')); if(!k){out.push('kein fiber');return;}
    var f=s[k],l=[];for(var i=0;f&&i<14;i++,f=f.return){var p=f.memoizedProps||{};
      l.push({t:typeof f.type==='string'?f.type:(f.type&&f.type.name)||'?',p:out.length<1?safe(p,0):Object.keys(p)});}
    out.push(l);});
  return JSON.stringify({ua:navigator.userAgent,url:location.href,lang:document.documentElement.lang,out:out.slice(0,2)});
})()
"""

sh("wm size 1920x1080"); sh("wm density 320")
sh("settings put system accelerometer_rotation 0")
adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
try:
    sh(f"am start -n {PKG}/.MainActivity"); time.sleep(12); shot("1-start")
    sh("input keyevent KEYCODE_DPAD_UP"); time.sleep(1); sh("input keyevent KEYCODE_DPAD_CENTER"); time.sleep(30); shot("2-seite")
    note("fiber", js(EXPLORE))
    print(js("""(function(){var e=[...document.querySelectorAll('[style*="livestreams/"]')][0];
      if(!e)return 'kein Bild'; e.click(); return 'geklickt'})()"""))
    time.sleep(12); shot("3-nach-klick")
    print(js("location.href"))
    note("spiel", js("document.body.outerHTML.replace(/<script[\\s\\S]*?<\\/script>/g,'')"))
finally:
    log = adb("logcat", "-d", "-t", "5000").decode(errors="replace").splitlines()
    note("logcat", "\n".join(l for l in log if re.search("unihockeytv|chromium|AndroidRuntime|WebView", l, re.I))[-9000:])
