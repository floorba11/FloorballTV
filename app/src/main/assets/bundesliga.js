// Liest die oeffentliche Seite saisonmanager.de/live: laufende und heutige Spiele sowie die letzten sieben Tage.
// Ergebnis: '' solange sie laedt, sonst JSON [{ spiel, ligaNr, heim, gast, zeit, status, heimTore, gastTore, abschnitt, link }].
(function () {
  function text(e) { return e ? e.textContent.replace(/\s+/g, ' ').trim() : ''; }
  var entries = document.querySelectorAll('ng-component ul > li'), games = [];
  if (!entries.length) {
    // Leer ist die Seite nur, wenn der Hinweis dazu da ist; der steht als einziger Absatz mit grossem Abstand.
    var note = document.querySelector('ng-component p.mt-8');
    return note && !/lade|loading/i.test(text(note)) ? '[]' : '';
  }
  [].forEach.call(entries, function (li) {
    var link = [].filter.call(li.querySelectorAll('a[href*="/spiel/"]'), function (a) { return a.textContent.indexOf(' – ') > 0; })[0];
    var id = link && link.getAttribute('href').match(/\/(\d+)[^\/]*\/spiel\/(\d+)/);
    if (!id) return;
    var teams = text(link).split(' – '), heading = text(li.parentNode.previousElementSibling);
    var goals = text(link.nextElementSibling).match(/^(\d+):(\d+)/);
    var time = text(li.firstElementChild).match(/(\d\d):(\d\d)/), day = text(li.firstElementChild).match(/(\d\d)\.(\d\d)\./);
    var running = !!li.querySelector('.text-red-600');
    var at = new Date();
    if (day) {
      at = new Date(at.getFullYear(), day[2] - 1, +day[1]);
      if (at.getTime() > Date.now() + 2 * 864e5) at.setFullYear(at.getFullYear() - 1);
    }
    at.setHours(time ? +time[1] : 12, time ? +time[2] : 0, 0, 0);
    var streams = [].map.call(li.querySelectorAll('a[target="_blank"]'), function (a) { return a.href; });
    var period = running && link.parentNode.lastElementChild;
    games.push({
      spiel: +id[2], ligaNr: +id[1], heim: teams[0], gast: teams.slice(1).join(' – '), zeit: at.getTime(),
      status: running ? 2 : /noch|upcoming/i.test(heading) ? 1 : 3,
      heimTore: goals ? goals[1] : '', gastTore: goals ? goals[2] : '',
      abschnitt: period && !/^\d/.test(text(period)) && period !== link ? text(period) : '',
      link: streams[streams.length - 1] || '' // die Aufzeichnung steht hinter dem Livestream
    });
  });
  return JSON.stringify(games);
})();
