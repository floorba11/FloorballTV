// Liest Resultat und Spieluhr aus den React-Daten einer Spielseite. SPIEL ist die Nummer des Spiels.
(function (SPIEL) {
  function fiberKey(e) { return Object.keys(e).find(function (k) { return k.indexOf('__reactFiber$') === 0; }); }
  var el = [].find.call(document.querySelectorAll('main, main *'), fiberKey);
  if (!el) return '';
  var f = el[fiberKey(el)];
  while (f.return) f = f.return;
  var stack = [(f.stateNode && f.stateNode.current) || f];
  while (stack.length) {
    var n = stack.pop(), p = n.memoizedProps;
    if (n.sibling) stack.push(n.sibling);
    if (n.child) stack.push(n.child);
    if (!p || typeof p !== 'object') continue;
    for (var k in p) {
      var g = p[k];
      if (!g || g.GameID !== SPIEL || !g.GameTime || g.GameStatusID === undefined) continue;
      return JSON.stringify({
        heimTore: g.HomeTeamScore == null ? '' : String(g.HomeTeamScore),
        gastTore: g.AwayTeamScore == null ? '' : String(g.AwayTeamScore),
        status: g.GameStatusID, uhr: g.LatestReportedGameClockSecond || 0, uhrMax: g.MaxClockSeconds || 0,
        uhrLaeuft: g.ClockIsRunning === true, uhrZeit: Date.parse(g.LatestEventTime) || 0
      });
    }
  }
  return '';
})(%SPIEL%);
