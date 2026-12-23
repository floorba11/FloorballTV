// Liest die Spiele aus den React-Daten der Startseite und laedt bei Bedarf weitere nach.
(function () {
  var el = [].find.call(document.querySelectorAll('main, main *'), function (e) {
    return Object.keys(e).some(function (k) { return k.indexOf('__reactFiber$') === 0; });
  });
  if (!el) return JSON.stringify({ spiele: [] });
  var f = el[Object.keys(el).find(function (k) { return k.indexOf('__reactFiber$') === 0; })];
  while (f.return) f = f.return;
  var top = (f.stateNode && f.stateNode.current) || f;

  var games = {}, order = [], blurbs = {}, stack = [top];
  while (stack.length) {
    var n = stack.pop(), p = n.memoizedProps;
    if (n.sibling) stack.push(n.sibling);
    if (n.child) stack.push(n.child);
    if (!p || typeof p !== 'object') continue;
    var g = p.gameHeader, b = p.blurb;
    if (g && g.GameID && !games[g.GameID]) { games[g.GameID] = g; order.push(g.GameID); }
    if (b && b.GameID && b.StreamInfoTitle) blurbs[b.GameID] = b;
  }

  var list = order.filter(function (id) {
    var g = games[id];
    return (g.NumberOfLiveStreams > 0 || blurbs[id]) && !g.Cancelled && !g.Postponed;
  }).map(function (id) {
    var g = games[id], b = blurbs[id] || {};
    return {
      id: id, liga: g.LeagueDisplayName || g.LeagueName || '', zeit: Date.parse(g.GameTime) || 0,
      heim: g.HomeTeamClubName || '', gast: g.AwayTeamClubName || '',
      heimLogo: g.HomeTeamClubLogoURL || '', gastLogo: g.AwayTeamClubLogoURL || '',
      heimTore: g.HideResult ? '' : String(g.HomeTeamScore == null ? '' : g.HomeTeamScore),
      gastTore: g.HideResult ? '' : String(g.AwayTeamScore == null ? '' : g.AwayTeamScore),
      status: g.GameStatusID || 0, live: b.IsLive === true, bild: b.ThumbnailURL || ''
    };
  });

  var clicks = window.__tvMehr || 0;
  if (order.length && list.length < 15 && clicks < 5 && window.__tvAnzahl !== order.length) {
    var more = [].find.call(document.querySelectorAll('button, [role="button"]'), function (e) {
      return /^(show more games|(mehr|weitere) spiele( an)?(zeigen)?)$/i.test(e.textContent.trim());
    });
    if (more) { window.__tvMehr = clicks + 1; window.__tvAnzahl = order.length; more.click(); }
  }
  return JSON.stringify({ spiele: list, alle: order.length, bilder: list.filter(function (g) { return g.bild; }).length });
})();
