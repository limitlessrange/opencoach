// Mock chrome: status bar, sidebar (>= 900 px) and floating tab bar. The Vandaag icon IS the small cairn.
(function () {
  const I = {
    vandaag: '<svg viewBox="0 0 24 24" class="ic"><path d="M5 20.5h14"/><path d="M6.5 20.5c-.6-2.6 1-3.6 5.5-3.6s6.1 1 5.5 3.6"/><path d="M8.2 16.9c-.5-2.1.9-3 3.8-3s4.3.9 3.8 3"/><path d="M9.6 13.9c-.4-1.9.6-2.7 2.4-2.7s2.8.8 2.4 2.7"/></svg>',
    dagen: '<svg viewBox="0 0 24 24" class="ic"><rect x="4" y="5.5" width="16" height="14" rx="2"/><path d="M4 10h16M8.5 3.5v3M15.5 3.5v3"/></svg>',
    trainingen: '<svg viewBox="0 0 24 24" class="ic"><path d="M3 12h4l2.5-5 4 10 2.5-5H21"/></svg>',
    watwerkt: '<svg viewBox="0 0 24 24" class="ic"><circle cx="6" cy="6" r="2.2"/><circle cx="18" cy="18" r="2.2"/><path d="M8 6h6a3 3 0 0 1 0 6h-4a3 3 0 0 0 0 6h6"/></svg>',
    dagboek: '<svg viewBox="0 0 24 24" class="ic"><rect x="5" y="3.5" width="14" height="17" rx="2"/><path d="M9 8h6M9 12h6M9 16h3"/></svg>',
    inst: '<svg viewBox="0 0 24 24" class="ic"><path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/></svg>',
  };
  const T = [['vandaag', 'Vandaag'], ['dagen', 'Dagen'], ['trainingen', 'Trainingen'], ['watwerkt', 'Wat werkt'], ['dagboek', 'Dagboek']];
  window.addEventListener('DOMContentLoaded', () => {
    const cur = document.body.dataset.tab || 'vandaag';
    const items = (cls) => T.map(([k, l]) => `<li><a href="#"${k === cur ? ' aria-current="page"' : ''}>${I[k]}<span>${l}</span></a></li>`).join('');
    document.body.insertAdjacentHTML('afterbegin',
      `<nav class="side" aria-label="Hoofdmenu"><div class="brand">${I.vandaag}<span>GarminCoach</span></div>` +
      T.map(([k, l]) => `<a href="#"${k === cur ? ' aria-current="page"' : ''}>${I[k]}<span>${l}</span></a>`).join('') +
      `<div class="sp"></div><a href="#">${I.inst}<span>Instellingen</span></a><div class="sync">Gesynchroniseerd om 07:12</div></nav>`);
    const app = document.querySelector('.app');
    if (!document.body.classList.contains('noStatus')) app.insertAdjacentHTML('beforebegin', '<div class="status"><span>9:41</span><span>●●●</span></div>');
    document.body.insertAdjacentHTML('beforeend', `<nav class="tabbar" aria-label="Tabs"><ul>${items()}</ul></nav>`);
    window.GC_ICONS = I;
  });
})();
