// Startet auf der Spielseite das gewuenschte Video und zeigt nur noch dieses.
// MARKE steht in der Adresse des Vorschaubilds: Kennung des Highlights oder 'livestreams/'.
// ART 'voll': Vollbild der Webseite (braucht danach eine Beruehrung), 'einfach': Video per CSS vergroessern.
// Ergebnis: 'video' (Bild steht), 'tippen' (laeuft, wartet auf die Beruehrung), 'login' oder 'suche'.
(function (MARKE, ART) {
  var tv = window.__tv = window.__tv || { runden: 0 };
  tv.runden++;

  function visible(e) { var r = e.getBoundingClientRect(); return r.width > 40 && r.height > 10; }
  function area(e) { var r = e.getBoundingClientRect(); return r.width * r.height; }
  function ours(e) { return (e.poster || '').indexOf(MARKE) >= 0; }

  // Der Live-Player steckt in einem Shadow-DOM und zeichnet je nach Geraet auf ein Canvas.
  function find(root, out) {
    root.querySelectorAll('video, vindral-controller, vindral-controller *').forEach(function (e) {
      if (e.localName === 'video') out.push(e);
      if (e.shadowRoot) find(e.shadowRoot, out);
    });
    root.querySelectorAll('canvas').forEach(function (e) { if (root !== document) out.push(e); });
    return out;
  }

  // Die Seite enthaelt den Player zweimal (Handy- und Desktop-Ansicht), einer davon ist unsichtbar und laeuft trotzdem.
  // Werbevideos haben kein Vorschaubild.
  var all = find(document, []).filter(function (e) {
    var hidden = e.localName === 'video' && !visible(e) && !document.fullscreenElement && !document.documentElement.hasAttribute('data-tv');
    if (hidden && e !== tv.bild) { e.muted = true; if (!e.paused) e.pause(); }
    return !hidden && (e.localName === 'canvas' || e.getRootNode() !== document || e.poster);
  });
  var running = all.filter(function (e) {
    return e.localName === 'canvas' ? visible(e) : !e.paused && e.readyState >= 2;
  }).sort(function (a, b) { return (ours(b) - ours(a)) || area(b) - area(a); });

  if (!running.length && !tv.bild) {
    // Highlights startet die Seite selbst; nur wenn das ausbleibt (und bei Livestreams) nachhelfen.
    var own = all.filter(ours)[0];
    if (tv.runden > (MARKE === 'livestreams/' ? 1 : 12) && tv.runden % 12 === 2) {
      var box = own && (own.closest('[data-shaka-player-container]') || own.parentElement);
      var pick = box && box.querySelector('button[aria-label="Play"]')
        || [].filter.call(document.querySelectorAll('[style*="' + MARKE + '"], img[src*="' + MARKE + '"]'), visible)[0];
      if (!pick && MARKE === 'livestreams/') {
        pick = [].filter.call(document.querySelectorAll('button, a, [role="button"], p'), function (e) {
          return visible(e) && /^(watch (live|replay)|(live|livestream|wiederholung|replay)( ansehen| anschauen| schauen)?)$/i
            .test(e.textContent.trim());
        })[0];
      }
      if (pick) pick.click(); else if (own) own.play().catch(function () {});
    }
    var login = /\/login/.test(location.pathname)
      || [].some.call(document.querySelectorAll('button'), function (e) {
        return visible(e) && /^(login or sign up|(einloggen|anmelden|login) oder .*)$/i.test(e.textContent.trim());
      });
    return login ? 'login' : 'suche';
  }

  // Das laufende Video merken; der Player kann es spaeter austauschen.
  if (!tv.bild || !tv.bild.isConnected || running.length && running.indexOf(tv.bild) < 0 && !tv.bild.paused) {
    if (!running.length) { tv.bild = null; return 'suche'; }
    tv.bild = running[0];
    var host = tv.bild.getRootNode().host;
    while (host && host.getRootNode().host) host = host.getRootNode().host;
    tv.live = host ? host.closest('vindral-controller') || host : null;
    tv.rahmen = tv.live ? tv.live.parentElement : tv.bild.closest('[data-shaka-player-container]') || tv.bild.parentElement;
    document.querySelectorAll('[data-tv-video],[data-tv-eltern]').forEach(function (e) {
      e.removeAttribute('data-tv-video'); e.removeAttribute('data-tv-eltern');
    });
    (tv.live || tv.bild).setAttribute('data-tv-video', '');
    for (var e = (tv.live || tv.bild).parentElement; e && e !== document.body; e = e.parentElement) e.setAttribute('data-tv-eltern', '');
  }
  all.forEach(function (e) { if (e !== tv.bild && e.localName === 'video' && !e.paused && !tv.live) e.pause(); }); // kein doppelter Ton
  if (tv.live) tv.live.removeAttribute('muted');
  else tv.bild.muted = false;

  if (!document.getElementById('tv-stil')) {
    var s = document.createElement('style');
    s.id = 'tv-stil';
    s.textContent = ':fullscreen{width:100%!important;height:100%!important;max-width:none!important;background:#000!important;aspect-ratio:auto!important}'
      + ':fullscreen video{width:100%!important;height:100%!important;object-fit:contain!important}'
      + ':fullscreen vindral-controller{width:100%!important;height:100%!important}'
      + 'html[data-tv] *{visibility:hidden!important}'
      + 'html[data-tv],html[data-tv] body{background:#000!important;overflow:hidden!important}'
      + 'html[data-tv] [data-tv-eltern]{transform:none!important;translate:none!important;scale:none!important;'
      + 'filter:none!important;backdrop-filter:none!important;perspective:none!important;contain:none!important;'
      + 'container-type:normal!important;will-change:auto!important;position:static!important;'
      + 'overflow:visible!important;opacity:1!important;clip-path:none!important}'
      + 'html[data-tv] [data-tv-video]{visibility:visible!important;position:fixed!important;inset:0!important;'
      + 'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;'
      + 'margin:0!important;transform:none!important;opacity:1!important;object-fit:contain!important;'
      + 'background:#000!important;z-index:2147483647!important}';
    document.head.appendChild(s);
  }

  if (ART === 'einfach') {
    if (document.fullscreenElement) document.exitFullscreen();
    document.documentElement.setAttribute('data-tv', '');
    return 'video';
  }
  document.documentElement.removeAttribute('data-tv');
  if (document.fullscreenElement) return 'video';
  if (!tv.wartet) {
    // Vollbild erlaubt der Browser nur nach einer Beruehrung; die App tippt dafuer einmal auf den Schirm.
    tv.wartet = true;
    var kinds = ['pointerdown', 'pointerup', 'mousedown', 'mouseup', 'touchstart', 'touchend', 'click'];
    var once = function (ev) {
      ev.stopImmediatePropagation(); // nicht als Pause oder Link verstehen
      if (ev.type !== 'click') return;
      ev.preventDefault();
      kinds.forEach(function (k) { window.removeEventListener(k, once, true); });
      tv.wartet = false;
      tv.rahmen.requestFullscreen().catch(function () {});
    };
    kinds.forEach(function (k) { window.addEventListener(k, once, true); });
  }
  return 'tippen';
})('%MARKE%', '%ART%');
