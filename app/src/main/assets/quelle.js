// Liest auf der Spielseite, wo das gewaehlte Video liegt. Die Seite kennt die Adresse nur, wenn man angemeldet ist
// und das Spiel sehen darf. MEDIUM ist die Nummer des Videos, 0 = der laufende Livestream.
// Ergebnis als JSON: { url, live } oder { grund: 'suche' | 'login' | 'abo' | 'wartet' }.
(function (MEDIUM) {
  // Videos der verdeckten Seite anhalten und ausblenden: Sie wuerden sonst ueber dem richtigen Video erscheinen und Leistung brauchen.
  [].forEach.call(document.querySelectorAll('video'), function (v) { v.pause(); });
  if (!document.getElementById('tv-verdeckt')) {
    var css = document.createElement('style');
    css.id = 'tv-verdeckt';
    css.textContent = 'video, canvas, vindral-controller { opacity: 0 !important; }';
    document.documentElement.appendChild(css);
  }
  function fiberKey(e) { return Object.keys(e).find(function (k) { return k.indexOf('__reactFiber$') === 0; }); }
  function result(o) { return JSON.stringify(o); }
  var el = [].find.call(document.querySelectorAll('main, main *, body > *'), fiberKey), items = [];
  if (el) {
    var f = el[fiberKey(el)];
    while (f.return) f = f.return;
    var stack = [(f.stateNode && f.stateNode.current) || f];
    while (stack.length && !items.length) {
      var n = stack.pop(), p = n.memoizedProps;
      if (n.sibling) stack.push(n.sibling);
      if (n.child) stack.push(n.child);
      if (p && Array.isArray(p.mediaItems) && p.mediaItems.length && p.mediaItems[0].GameMediaItemID) items = p.mediaItems;
    }
  }
  var item = items.filter(function (i) {
    return MEDIUM ? i.GameMediaItemID === MEDIUM : i.GameMediaItemTypeID === 1 && i.LiveStreamState === 3;
  })[0];
  if (item && item.RequiresSubscription && !item.MemberHasSubscription) return result({ grund: 'abo' });
  var url = item && (item.VideoURL || '').trim();
  if (url) {
    // So uebergibt die Webseite den Livestream auch an andere Abspielgeraete.
    var token = (item.VindralAuthenticationToken || '').trim();
    if (item.LiveStreamProviderID === 9 && token && url.indexOf('authToken') < 0) {
      url += (url.indexOf('?') < 0 ? '?' : '&') + 'authToken=' + encodeURIComponent(token);
    }
    return result({ url: url, live: item.GameMediaItemTypeID === 1 && item.LiveStreamState === 3 });
  }
  var login = /\/login/.test(location.pathname) || [].some.call(document.querySelectorAll('button'), function (e) {
    return e.offsetWidth > 40 && /^(login or sign up|(einloggen|anmelden|login) oder .*)$/i.test(e.textContent.trim());
  });
  return result({ grund: login ? 'login' : !MEDIUM && items.length ? 'wartet' : 'suche' });
})(%MEDIUM%);
