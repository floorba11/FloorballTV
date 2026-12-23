// Liest Highlights, Wiederholungen, Livestreams und Spielplaene aus den React-Daten der Mediathek
// und scrollt weiter, damit die Seite mehr nachlaedt.
(function () {
  function fiberKey(e) { return Object.keys(e).find(function (k) { return k.indexOf('__reactFiber$') === 0; }); }
  var el = [].find.call(document.querySelectorAll('main, main *'), fiberKey);
  if (!el) return '{"da":false,"liste":[]}';
  var f = el[fiberKey(el)];
  while (f.return) f = f.return;
  var ready = false, found = {}, stack = [(f.stateNode && f.stateNode.current) || f];

  function add(o, clock) {
    if (!o.GameID || !o.HomeName || !o.AwayName) return;
    found[o.GameID + '/' + (o.MediaItemID || 0)] = {
      spiel: o.GameID, medium: o.MediaItemID || 0, live: o.Live === true,
      liga: o.Title || '', zeit: Date.parse(o.Time) || 0,
      heim: o.HomeName, gast: o.AwayName, heimLogo: o.HomeLogo || '', gastLogo: o.AwayLogo || '',
      heimTore: o.HomeScore == null ? '' : String(o.HomeScore), gastTore: o.AwayScore == null ? '' : String(o.AwayScore),
      bild: (o.Image && (o.Image.PictureURL || o.Image.ThumbnailURL)) || '',
      stream: o.Stream !== false
    };
    if (clock) Object.assign(found[o.GameID + '/' + (o.MediaItemID || 0)], clock);
  }

  function game(g, live, picture) {
    add({ GameID: g.GameID, Live: live, Title: g.LeagueName, Time: g.GameTime,
      HomeName: g.HomeTeamClubName, AwayName: g.AwayTeamClubName,
      HomeLogo: g.HomeTeamClubLogoURL, AwayLogo: g.AwayTeamClubLogoURL,
      HomeScore: g.HomeTeamScore, AwayScore: g.AwayTeamScore,
      Image: { PictureURL: picture }, Stream: live || g.NumberOfLiveStreams > 0 }, {
      status: g.GameStatusID, uhr: g.LatestReportedGameClockSecond || 0, uhrMax: g.MaxClockSeconds || 0,
      uhrLaeuft: g.ClockIsRunning === true, uhrZeit: Date.parse(g.LatestEventTime) || 0
    });
  }

  var fixtures = /\/(fixtures|games)$/.test(location.pathname);

  while (stack.length) {
    var n = stack.pop(), p = n.memoizedProps;
    if (n.sibling) stack.push(n.sibling);
    if (n.child && !(p && p.mode === 'hidden')) stack.push(n.child); // verdeckte alte Seiten auslassen
    if (fixtures && p && typeof p === 'object') {
      Object.keys(p).forEach(function (k) {
        [].concat(p[k]).forEach(function (g) {
          if (!g || !g.GameID || !g.GameTime || !g.HomeTeamClubName) return;
          ready = true;
          // Vor der Auslosung stehen Platzhalter ohne Teams im Spielplan; beendete Spiele gehoeren nicht hierher.
          if (!g.Cancelled && !g.Postponed && g.GameStatusID !== 3 && g.HomeTeamClubName !== g.AwayTeamClubName) game(g, false, '');
        });
      });
      continue;
    }
    var b = p && typeof p === 'object' && p.blurb;
    if (!b || typeof b !== 'object') continue;
    ready = true;
    add(b);
    if (Array.isArray(b.Content)) b.Content.forEach(function (c) { if (c) add(c); });
    var g = b.GameHeaderInfo;
    if (g && b.IsLive === true) { // laufender Livestream auf der Startseite
      game(g, true, b.ThumbnailURL);
    }
  }
  window.scrollTo(0, document.documentElement.scrollHeight);
  return JSON.stringify({ da: ready, liste: Object.keys(found).map(function (k) { return found[k]; }) });
})();
