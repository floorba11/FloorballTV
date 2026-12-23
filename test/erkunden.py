import sys
sys.argv = ["x"]
src = open("test/emulator.py").read().split("\nfailed = []")[0]
exec(src)
sh("wm size 1920x1080"); sh("wm density 320")
adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
sh(f"cmd locale set-app-locales {PKG} --locales de-CH")
DUMP = r"""(function(){
 var el=[].find.call(document.querySelectorAll('main, main *'),e=>Object.keys(e).some(k=>k.startsWith('__reactFiber$')));
 if(!el) return 'kein React';
 var f=el[Object.keys(el).find(k=>k.startsWith('__reactFiber$'))]; while(f.return)f=f.return;
 var top=f.stateNode.current||f, st=[top], seen={}, out=[];
 function safe(o,d){ if(o===null||typeof o!=='object')return typeof o==='function'?'fn':(typeof o==='string'?o.slice(0,160):o); if(o.$$typeof||o instanceof Node)return 'react'; if(d>3)return '...'; if(Array.isArray(o))return ['#'+o.length].concat(o.slice(0,2).map(x=>safe(x,d+1))); var r={};Object.keys(o).slice(0,70).forEach(k=>{if(o[k]!==null&&o[k]!==''&&!/Base64|URLimage|^Tab/.test(k))r[k]=safe(o[k],d+1)});return r;}
 while(st.length){var n=st.pop(),p=n.memoizedProps; if(n.sibling)st.push(n.sibling); if(n.child)st.push(n.child);
  if(!p||typeof p!=='object')continue; var s; Object.keys(p).forEach(k=>{var v=p[k]; if(!v||typeof v!=='object'||v.$$typeof||v instanceof Node||k==='style'||k==='children'||k==='messages')return;
   var a=Array.isArray(v)?v[0]:v; if(!a||typeof a!=='object'||a.$$typeof)return; var sig=k+':'+Object.keys(a).slice(0,12).join(); if(seen[sig]){seen[sig]++;return;} seen[sig]=1; if(/GameID|Video|Stream|League|Club|Thumbnail/i.test(Object.keys(a).join()))out.push([k,safe(v,0)]);});}
 return JSON.stringify({url:location.href,out:out.slice(0,14),h:[...document.querySelectorAll('h1,h2,h3')].map(x=>x.textContent)});})()"""
NET = r"""JSON.stringify([...new Set(performance.getEntriesByType('resource').map(r=>r.name).filter(u=>!/_next\/static|blob\.core|cloudfront|\.(png|jpg|svg|css|woff2)/.test(u)))].map(u=>u.slice(0,400)).slice(0,30))"""
def open_(u):
    sh(f"am force-stop {PKG}"); sh(f"am start -n {PKG}/.WebActivity --es url '{u}'"); time.sleep(16)
def dump(n):
    note("d-" + n, js(DUMP)); note("n-" + n, js(NET)); print("INFO: ", n, js("location.href"), js("document.querySelectorAll('main *').length"), flush=True)
B = "https://myapp.swissunihockey.ch/league-organizer/1"
CL = "(i=>{const b=[...document.querySelectorAll('button,a,[role=button],p')].filter(e=>/^(alle anzeigen|show all)$/i.test(e.textContent.trim())&&!e.querySelector('p'));if(b[i])b[i].click();return b.map(e=>e.tagName+':'+(e.closest('a')||{}).href).join()+' von '+b.length})"
def versuch(f):
    try:
        f()
    except Exception as e:
        print("INFO: Fehler", type(e).__name__, e, flush=True)
        log = adb("logcat", "-d", "-t", "6000").decode(errors="replace").splitlines()
        note("logcat", "\n".join(l for l in log if re.search("unihockeytv|chromium|AndroidRuntime|lowmemory|DEBUG  ", l))[-6000:])
def warte(code, n=20):
    for _ in range(n):
        if js(code): return
        time.sleep(2)
def alle(i, n):
    open_(B + "/play"); warte("document.querySelectorAll('main *').length>350"); time.sleep(3)
    print("INFO: Knoepfe", js(CL + f"({i})"), flush=True); time.sleep(9); dump(n)
    for _ in range(3):
        js("window.scrollTo(0,document.documentElement.scrollHeight)"); time.sleep(3)
    print("INFO: gescrollt", n, js("document.querySelectorAll('main *').length"), js("document.querySelector('main').innerText.replace(/\\n+/g,' | ').slice(0,900)"), flush=True)
    note("n2-" + n, js(NET))
def video():
    open_(B + "/play"); warte("document.querySelectorAll('main *').length>350"); time.sleep(3)
    print("INFO: Highlight", js("(()=>{const e=[...document.querySelectorAll('[style*=thumbnailforvideoid],img[src*=thumbnailforvideoid]')][0];if(!e)return 'nichts';e.click();return e.outerHTML.slice(0,300)})()"), flush=True)
    time.sleep(10); dump("video"); shot("video")
    print("INFO: Video", js("location.href+' '+[...document.querySelectorAll('video,iframe')].map(v=>v.outerHTML.slice(0,500)).join(' || ')"), js("document.querySelector('main').innerText.replace(/\\n+/g,' | ').slice(0,500)"), flush=True)
sh(f"am start -n {PKG}/.MainActivity"); time.sleep(20)
versuch(video)
def spiel():
    open_("https://myapp.swissunihockey.ch/game-view/110138"); dump("spiel")
    print("INFO: Spiel", js("[...document.querySelectorAll('[style*=thumbnailforvideoid],img[src*=thumbnailforvideoid],[style*=livestreams],video')].length"), flush=True)
versuch(spiel)
