// Sicherheitsabfrage vor Aktionen, Kopieren-Knöpfe und automatisches Neuladen während einer Aktualisierung.
document.addEventListener('submit', function (e) {
  var msg = e.target.getAttribute('data-confirm');
  if (msg && !window.confirm(msg)) { e.preventDefault(); return; }
  var btn = e.target.querySelector('button');
  if (btn && e.target.method.toLowerCase() === 'post') {
    setTimeout(function () { btn.disabled = true; btn.textContent = 'Bitte warten …'; }, 0);
  }
});

document.addEventListener('click', function (e) {
  var el = e.target.closest('[data-copy]');
  if (!el) return;
  e.preventDefault();
  navigator.clipboard.writeText(el.getAttribute('data-copy')).then(function () {
    var old = el.textContent; el.textContent = 'Kopiert ✓';
    setTimeout(function () { el.textContent = old; }, 1500);
  });
});

if (document.body.getAttribute('data-refreshing') === '1') {
  var poll = function () {
    fetch('/status', { credentials: 'same-origin' }).then(function (r) { return r.json(); }).then(function (s) {
      if (!s.refreshing) window.location.reload(); else setTimeout(poll, 3000);
    }).catch(function () { setTimeout(poll, 5000); });
  };
  setTimeout(poll, 3000);
}
