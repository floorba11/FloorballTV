// Liest Resultat, Spieluhr und Paesse aus den React-Daten einer Spielseite. SPIEL ist die Nummer des Spiels.
// paesse: Nummer des Videos (0 = Livestream) zu 'gratis', 'da' (gekauft) oder 'noetig'; leer, wenn nicht angemeldet.
(function (SPIEL) {
  // Videos der verdeckten Seite anhalten und ausblenden: Sie wuerden sonst ueber dem richtigen Video erscheinen und Leistung brauchen.
  [].forEach.call(document.querySelectorAll('video'), function (v) { v.pause(); });
  if (!document.getElementById('tv-verdeckt')) {
    var css = document.createElement('style');
    css.id = 'tv-verdeckt';
    css.textContent = 'video, canvas, vindral-controller { opacity: 0 !important; }';
    document.documentElement.appendChild(css);
  }
  function fiberKey(e) { return Object.keys(e).find(function (k) { return k.indexOf('__reactFiber$') === 0; }); }
  var el = [].find.call(document.querySelectorAll('main, main *'), fiberKey);
  if (!el) return '';
  var f = el[fiberKey(el)], state = null, passes = {};
  while (f.return) f = f.return;
  var stack = [(f.stateNode && f.stateNode.current) || f];
  while (stack.length) {
    var n = stack.pop(), p = n.memoizedProps;
    if (n.sibling) stack.push(n.sibling);
    if (n.child) stack.push(n.child);
    if (!p || typeof p !== 'object') continue;
    if (Array.isArray(p.mediaItems)) {
      p.mediaItems.forEach(function (m) {
        if (!m || !m.GameMediaItemID || (m.GameID && m.GameID !== SPIEL)) return;
        passes[m.GameMediaItemTypeID === 1 ? 0 : m.GameMediaItemID] =
          !m.RequiresSubscription ? 'gratis' : m.MemberHasSubscription ? 'da' : 'noetig';
      });
    }
    if (state) continue;
    for (var k in p) {
      var g = p[k];
      if (!g || g.GameID !== SPIEL || !g.GameTime || g.GameStatusID === undefined) continue;
      state = {
        heimTore: g.HomeTeamScore == null ? '' : String(g.HomeTeamScore),
        gastTore: g.AwayTeamScore == null ? '' : String(g.AwayTeamScore),
        status: g.GameStatusID, uhr: g.LatestReportedGameClockSecond || 0, uhrMax: g.MaxClockSeconds || 0,
        uhrLaeuft: g.ClockIsRunning === true, uhrZeit: Date.parse(g.LatestEventTime) || 0
      };
      break;
    }
  }
  if (!state) return '';
  state.paesse = passes;
  return JSON.stringify(state);
})(%SPIEL%);
