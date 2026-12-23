// Liest Highlights, Wiederholungen und Livestreams aus den React-Daten der Mediathek
// und scrollt weiter, damit die Seite mehr nachlaedt.
(function () {
  function fiberKey(e) { return Object.keys(e).find(function (k) { return k.indexOf('__reactFiber$') === 0; }); }
  var el = [].find.call(document.querySelectorAll('main, main *'), fiberKey);
  if (!el) return '[]';
  var f = el[fiberKey(el)];
  while (f.return) f = f.return;
  var found = {}, stack = [(f.stateNode && f.stateNode.current) || f];

  function add(o) {
    if (!o.GameID || !o.HomeName || !o.AwayName) return;
    found[o.GameID + '/' + (o.MediaItemID || 0)] = {
      spiel: o.GameID, medium: o.MediaItemID || 0, live: o.Live === true,
      liga: o.Title || '', zeit: Date.parse(o.Time) || 0,
      heim: o.HomeName, gast: o.AwayName, heimLogo: o.HomeLogo || '', gastLogo: o.AwayLogo || '',
      heimTore: o.HomeScore == null ? '' : String(o.HomeScore), gastTore: o.AwayScore == null ? '' : String(o.AwayScore),
      bild: (o.Image && (o.Image.PictureURL || o.Image.ThumbnailURL)) || ''
    };
  }

  while (stack.length) {
    var n = stack.pop(), p = n.memoizedProps;
    if (n.sibling) stack.push(n.sibling);
    if (n.child) stack.push(n.child);
    var b = p && typeof p === 'object' && p.blurb;
    if (!b || typeof b !== 'object') continue;
    add(b);
    if (Array.isArray(b.Content)) b.Content.forEach(function (c) { if (c) add(c); });
    var g = b.GameHeaderInfo;
    if (g && b.IsLive === true) { // laufender Livestream auf der Startseite
      add({ GameID: g.GameID, Live: true, Title: g.LeagueName, Time: g.GameTime,
        HomeName: g.HomeTeamClubName, AwayName: g.AwayTeamClubName,
        HomeLogo: g.HomeTeamClubLogoURL, AwayLogo: g.AwayTeamClubLogoURL,
        HomeScore: g.HomeTeamScore, AwayScore: g.AwayTeamScore, Image: { PictureURL: b.ThumbnailURL } });
    }
  }
  window.scrollTo(0, document.documentElement.scrollHeight);
  return JSON.stringify(Object.keys(found).map(function (k) { return found[k]; }));
})();
