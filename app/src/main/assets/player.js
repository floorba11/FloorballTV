// Startet auf der Spielseite das gewuenschte Video und zeigt nur noch dieses.
// MARKE steht in der Adresse des Vorschaubilds: Kennung des Highlights oder 'livestreams/'.
// Ergebnis: 'video' (laeuft im Vollbild), 'login' (Anmeldung noetig) oder 'suche'.
(function (MARKE) {
  function visible(e) { var r = e.getBoundingClientRect(); return r.width > 40 && r.height > 10; }

  var own = [].find.call(document.querySelectorAll('video'), function (e) {
    return (e.poster || '').indexOf(MARKE) >= 0;
  });

  // 1. Vorschaubild oder Knopf des Videos einmal anklicken
  if (!own && !window.__tvGeklickt) {
    var pick = [].find.call(document.querySelectorAll('[style*="' + MARKE + '"], img[src*="' + MARKE + '"]'), visible);
    if (!pick && MARKE === 'livestreams/') {
      pick = [].find.call(document.querySelectorAll('button, a, [role="button"], p'), function (e) {
        return visible(e) && /^(watch (live|replay)|(live|livestream|wiederholung|replay)( ansehen| anschauen| schauen)?)$/i
          .test(e.textContent.trim());
      });
    }
    if (pick) { window.__tvGeklickt = true; pick.click(); return 'suche'; }
  }

  // 2. Dieses, sonst das groesste Video bildschirmfuellend machen
  var v = own || [].filter.call(document.querySelectorAll('video'), function (e) {
    return e.hasAttribute('data-tv-video') || visible(e);
  }).sort(function (a, b) { return b.offsetWidth * b.offsetHeight - a.offsetWidth * a.offsetHeight; })[0];
  if (v) {
    if (!document.getElementById('tv-stil')) {
      var s = document.createElement('style');
      s.id = 'tv-stil';
      s.textContent = 'html[data-tv] *{visibility:hidden!important}'
        + 'html[data-tv],html[data-tv] body{background:#000!important;overflow:hidden!important}'
        + 'html[data-tv] [data-tv-eltern]{transform:none!important;translate:none!important;scale:none!important;'
        + 'filter:none!important;backdrop-filter:none!important;perspective:none!important;contain:none!important;'
        + 'container-type:normal!important;will-change:auto!important;position:static!important;'
        + 'overflow:visible!important;opacity:1!important;clip-path:none!important}'
        + 'html[data-tv] video[data-tv-video]{visibility:visible!important;position:fixed!important;inset:0!important;'
        + 'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;'
        + 'margin:0!important;transform:none!important;opacity:1!important;object-fit:contain!important;'
        + 'background:#000!important;z-index:2147483647!important}';
      document.head.appendChild(s);
    }
    if (!v.hasAttribute('data-tv-video')) {
      document.querySelectorAll('[data-tv-video],[data-tv-eltern]').forEach(function (e) {
        e.removeAttribute('data-tv-video'); e.removeAttribute('data-tv-eltern');
      });
      v.setAttribute('data-tv-video', '');
      for (var e = v.parentElement; e && e !== document.body; e = e.parentElement) e.setAttribute('data-tv-eltern', '');
      v.muted = false;
      v.play().catch(function () {});
    }
    document.documentElement.setAttribute('data-tv', '');
    return v.readyState >= 2 ? 'video' : 'suche';
  }

  // 3. Ohne Anmeldung zeigt die Seite statt des Videos einen Anmeldedialog
  var login = /\/login/.test(location.pathname)
    || [].some.call(document.querySelectorAll('button'), function (e) {
      return visible(e) && /^(login or sign up|(einloggen|anmelden|login) oder .*)$/i.test(e.textContent.trim());
    });
  return login ? 'login' : 'suche';
})('%MARKE%');
