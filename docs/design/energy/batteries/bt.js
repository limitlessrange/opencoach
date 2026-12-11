// Mocks for Lichaam, gevoel en hoofd (ADR 0035; docs/design/energy/batteries.md). Synthetic data only: no network, no storage.
// Words: verbatim from ADR 0035 §7 and ADR 0034 §12, plus the one proposed row battery.step.saved (marked NEW).
// Date: Monday 7 December 2026 (group B); yesterday Sunday 6 December (group A), as ADR 0035 §1.3.
const Q = new URLSearchParams(location.search);

const W = {
  title: 'Lichaam, gevoel en hoofd',
  intro: 'Negen korte zinnen en één vraag. Kies bij elke zin hoe goed hij klopt.',
  introY: 'Negen korte zinnen over gisteren en één vraag.',
  start: 'Beginnen', progressCard: '{n} van {total} ingevuld', kept: 'Wat je al invulde, is bewaard.', resume: 'Verder', change: 'Aanpassen',
  stepProgress: 'Vraag {n} van {total}', hint: 'Kies hoe goed deze zin klopt voor vandaag.', hintY: 'Kies hoe goed deze zin klopt voor gisteren.',
  back: 'Vorige', next: 'Volgende', skip: 'Sla over', errDate: 'Deze dag kun je niet meer aanpassen.',
  saved: 'Opgeslagen.', // NEW: battery.step.saved (proposed amendment of ADR 0035 §7.4)
  scoreAlt: '{part}: {n} van 100', none: 'Te weinig antwoorden', noneAlt: '{part}: te weinig antwoorden',
  explain: ['Hier vul je zelf in hoe vol je lichaam, je gevoel en je hoofd zijn. 100 is vol, 0 is leeg.',
    'Het is hoe jij het voelt, geen meting. Je energie van Garmin staat er los van.',
    'Elke dag krijg je per deel één vaste zin en twee zinnen die wisselen.'],
  old: 'Moeheid: {feeling}', oldNote: 'Toen vroeg de app hoe moe je was.',
  consentWhat: 'We bewaren wat je vastlegt en je antwoorden over lichaam, gevoel en hoofd. We bewaren ook je eerdere antwoorden over moeheid en je antwoord over medicijnen. En je energie uit Garmin.',
  // ADR 0034 §12 (reused)
  close: 'Sluiten', saveFailed: 'Niet opgeslagen.', retry: 'Opnieuw', what: 'Wat is dit?',
  over: 'Ging je vandaag over je grens?', overY: 'Ging je gisteren over je grens?', yes: 'Ja', no: 'Nee',
  overYes: 'Over je grens: ja', overNo: 'Over je grens: nee', check4: 'Erg moe',
};
const PART = { BODY: 'Lichaam', FEELING: 'Gevoel', MIND: 'Hoofd' };
const ANSWERS = ['Klopt niet', 'Klopt een beetje', 'Klopt half', 'Klopt grotendeels', 'Klopt helemaal'];
const ST = { // §7.2 (today)
  BODY_STRENGTH: 'Mijn lichaam had vandaag genoeg kracht voor wat ik deed.',
  BODY_AFTER_BREAK: 'Na een pauze voelde mijn lichaam weer uitgerust.',
  BODY_PAIN: 'Ik had vandaag weinig last van pijn of spanning in mijn lijf.',
  FEELING_CALM: 'Ik voelde me vandaag rustig vanbinnen.',
  FEELING_COPE: 'Ik kon goed omgaan met wat er vandaag gebeurde.',
  FEELING_NEEDS: 'Ik kon vandaag zeggen wat ik nodig had.',
  MIND_CLEAR: 'Mijn hoofd voelde vandaag helder.',
  MIND_FOCUS: 'Ik kon me goed bij één ding houden.',
  MIND_CONVERSATION: 'Een gesprek volgen ging vandaag goed.',
  MIND_SWITCH: 'Ik kon schakelen tussen dingen zonder dat het te veel werd.',
};
const SY = { // §7.3 (yesterday)
  BODY_STRENGTH: 'Mijn lichaam had gisteren genoeg kracht voor wat ik deed.',
  BODY_WOKE_RESTED: 'Ik werd gisterochtend uitgerust wakker.',
  BODY_WALK: 'Een stukje lopen of traplopen ging gisteren goed.',
  BODY_PAIN: 'Ik had gisteren weinig last van pijn of spanning in mijn lijf.',
  FEELING_CALM: 'Ik voelde me gisteren rustig vanbinnen.',
  FEELING_CONTACT: 'Contact met anderen gaf me gisteren energie.',
  FEELING_TOMORROW: 'Ik keek gisteren met een goed gevoel naar vandaag.',
  MIND_CLEAR: 'Mijn hoofd voelde gisteren helder.',
  MIND_STIMULI: 'Geluid, licht en drukte waren gisteren goed te doen.',
  MIND_PLAN: 'Ik kon dingen onthouden en plannen.',
};
const TODAY = ['BODY_STRENGTH', 'BODY_AFTER_BREAK', 'BODY_PAIN', 'FEELING_CALM', 'FEELING_COPE', 'FEELING_NEEDS', 'MIND_CLEAR', 'MIND_FOCUS', 'MIND_CONVERSATION'];
const YDAY = ['BODY_STRENGTH', 'BODY_WOKE_RESTED', 'BODY_WALK', 'FEELING_CALM', 'FEELING_CONTACT', 'FEELING_TOMORROW', 'MIND_CLEAR', 'MIND_STIMULI', 'MIND_PLAN'];

const fill = (s, v) => s.replace(/\{(\w+)\}/g, (_, k) => v[k]);
const PATH = {
  check: '<path d="M5 12.5l4.5 4.5L19 7"/>', chevL: '<path d="M15 5l-7 7 7 7"/>', chevR: '<path d="M9 5l7 7-7 7"/>',
  plus: '<path d="M12 5v14M5 12h14"/>', gear: '<circle cx="12" cy="12" r="3"/><circle cx="12" cy="12" r="6.5"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/>',
  energy: '<path d="M3 7c3 0 4.5 10 8.5 10S16 9 18 9"/><circle cx="20.5" cy="9" r="1.6"/>',
  cairn: '<path d="M4 19h16M6 15h12M9 11h7"/>', coach: '<path d="M4 5h16v11H9.5L5 20v-4H4z"/>', verloop: '<path d="M4 4v16h16"/><path d="M7.5 15l4-4.5 3 3L20 7"/>',
};
const svg = (n, cls = 'i') => `<svg class="${cls}" viewBox="0 0 24 24" aria-hidden="true" focusable="false">${PATH[n]}</svg>`;
const chev = `<svg class="ui-chev" viewBox="0 0 24 24" width="20" height="20" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="m9 6 6 6-6 6"/></svg>`;
const cap = (t) => `<p class="mock-cap">Mock: ${t}</p>`;

/** The saved tally: `ans` = 10 entries, a number (stored) or null (open); `here` = the screen (1-10) or 0. */
function tally(ans, here = 0) {
  const sq = (i) => `<i${ans[i] != null ? ' data-on' : ''}${here === i + 1 ? ' data-here' : ''}></i>`;
  const g = (a, b) => `<span>${Array.from({ length: b - a }, (_, k) => sq(a + k)).join('')}</span>`;
  return `<div class="bt-tally"${here ? ' data-here' : ''} aria-hidden="true">${g(0, 3)}${g(3, 6)}${g(6, 9)}${g(9, 10)}</div>`;
}

/** Parse ?ans=3,2,_,1 into 10 entries. */
function parseAns(s, n) {
  if (s) { const a = s.split(',').map((x) => (x === '_' || x === '' ? null : Number(x))); while (a.length < 10) a.push(null); return a; }
  return Array.from({ length: 10 }, (_, i) => (i < n - 1 ? [3, 2, 2, 1, 2, 3, 2, 1, 3, 0][i] : null));
}

/**
 * One step screen. o: { n 1-10, y yesterday, stored (answer index stored for THIS screen or null), saved (show the cue),
 * state 'pending' | 'failed' | '', tap (the tapped answer index), ans, item (override the statement key) }.
 */
function stepHTML(o) {
  const items = o.y ? YDAY : TODAY;
  const ten = o.n === 10;
  const key = o.item || items[o.n - 1];
  const part = ten ? null : PART[key.split('_')[0]];
  const text = ten ? (o.y ? W.overY : W.over) : (o.y ? SY : ST)[key];
  const busy = o.state === 'pending';
  const labels = ten ? [W.yes, W.no] : ANSWERS;
  const opts = labels.map((l, i) => {
    const on = o.stored === i;
    const pend = busy && o.tap === i;
    return `<button type="button" class="ed-opt" role="radio" aria-checked="${on}"${busy ? ' aria-disabled="true"' : ''}${pend ? ' data-pending' : ''}${on || (o.stored == null && i === 0) ? '' : ' tabindex="-1"'}>${l}${on ? svg('check') : ''}</button>`;
  }).join('');
  const slot = o.state === 'failed'
    ? `<p class="bt-fail" role="alert">${W.saveFailed}<button type="button" class="en-textbtn">${W.retry}</button></p>`
    : ten ? '' : `<p class="bt-hint" id="bt-hint">${o.y ? W.hintY : W.hint}</p>`;
  const verb = o.stored != null
    ? `<button type="button" class="en-textbtn bt-next"${busy ? ' aria-disabled="true"' : ''}>${W.next}${svg('chevR')}</button>`
    : `<button type="button" class="en-textbtn bt-skip"${busy ? ' aria-disabled="true"' : ''}>${W.skip}${svg('chevR')}</button>`;
  return `<div class="en-scrim"><div class="en-sheet bt-sheet" role="dialog" aria-modal="true" aria-label="${W.title}">
  <div class="en-sheet-in bt-in">
    <div class="bt-bar">
      ${o.n > 1 ? `<button type="button" class="en-textbtn bt-back">${svg('chevL')}${W.back}</button>` : ''}
      <button type="button" class="en-textbtn bt-close">${W.close}</button>
    </div>
    <p class="bt-progress" tabindex="-1">${o.saved && !o.state ?`<span class="bt-saved">${svg('check')}${W.saved}</span>` : ''}<span class="bt-of">${fill(W.stepProgress, { n: o.n, total: 10 })}</span></p>
    ${tally(o.ans, o.n)}
    <div class="bt-q${ten ? ' bt-ten' : ''}">
      ${ten ? `<h2 class="bt-statement" id="bt-s">${text}</h2>` : `<h2 class="bt-part">${part}</h2><p class="bt-statement" id="bt-s">${text}</p>`}
    </div>
    ${ten && o.state !== 'failed' ? '' : `<div class="bt-slot">${slot}</div>`}
    <div class="ed-opts bt-answers${ten ? ' ed-two' : ''}" role="radiogroup" aria-labelledby="bt-s"${ten ? '' : ' aria-describedby="bt-hint"'}>${opts}</div>
    <div class="bt-foot">${verb}</div>
  </div></div></div>`;
}

/** The fit check: where the last control ends against the usable phone height (797 - 34 = 763). */
function fit() {
  const frame = document.querySelector('.mock-phone');
  const foot = document.querySelector('.bt-foot');
  const answers = document.querySelector('.bt-answers');
  if (!frame || !foot) return null;
  const top = frame.getBoundingClientRect().top;
  const r = (el) => Math.round(el.getBoundingClientRect().bottom - top);
  const first = Math.round(answers.firstElementChild.getBoundingClientRect().top - top);
  return { footBottom: r(foot), limit: 763, fits: r(foot) <= 763, firstAnswerTop: first, statementLines: Math.round(document.querySelector('.bt-statement').scrollHeight / parseFloat(getComputedStyle(document.querySelector('.bt-statement')).lineHeight)) };
}

/** The three-row block of a complete day. scores: {BODY, FEELING, MIND} (null = too few answers). */
function rowsHTML(scores) {
  return `<ul class="bt-rows">${Object.entries(PART).map(([k, name]) => {
    const n = scores[k];
    const alt = n == null ? fill(W.noneAlt, { part: name }) : fill(W.scoreAlt, { part: name, n });
    return `<li class="bt-row"><span class="ed-sr">${alt}</span><span class="bt-name" aria-hidden="true">${name}</span>${n == null
      ? `<span class="bt-none" aria-hidden="true">${W.none}</span>`
      : `<span class="bt-track" aria-hidden="true"><i style="width:${n}%"></i></span><span class="bt-n" aria-hidden="true">${n}</span>`}</li>`;
  }).join('')}</ul>`;
}

const explainHTML = (open = false) => `<details class="ui-explain ed-explain"${open ? ' open' : ''}><summary>${W.what}</summary><div class="ui-explain-body">${W.explain.map((p) => `<p>${p}</p>`).join('')}</div></details>`;

/**
 * The card (block 4). state: new | partial | complete | old | both | past | dateError. y = the Gisteren view.
 */
function cardHTML(state, { y = false, ans, open = false } = {}) {
  const h = `<h2 id="bt-h-${state}${y ? 'y' : ''}" class="ed-h2" tabindex="-1">${W.title}</h2>`;
  const sec = (inner, label = true) => `<section class="ed-panel bt-card"${label ? ` aria-labelledby="bt-h-${state}${y ? 'y' : ''}"` : ` aria-label="${fill(W.old, { feeling: W.check4 })}"`}>${inner}</section>`;
  // the old row's own over-limit line only when the day has no battery answer about it (one "Over je grens" line per day)
  const oldLines = (withOver) => `<div class="bt-old"><p class="en-p">Moeheid: <b>${W.check4}</b></p>${withOver ? `<p class="en-p">${W.overYes}</p>` : ''}<p class="en-p2">${W.oldNote}</p></div>`;
  if (state === 'new') return sec(`${h}<p class="en-p">${y ? W.introY : W.intro}</p><button type="button" class="en-secondary en-heavy" aria-haspopup="dialog">${W.start}</button>${explainHTML(open)}`);
  // midnight passed with the Gisteren flow open: the date is no longer editable, so the reloaded card is the past form (rows, no verb)
  if (state === 'dateError') return sec(`${h}<p class="en-p en-rule bt-alert" role="alert">${W.errDate}</p>${rowsHTML({ BODY: 75, FEELING: 58, MIND: null })}${explainHTML(open)}`);
  if (state === 'partial') {
    const a = ans || [3, 2, null, 1, null, null, null, null, null, null];
    const n = a.filter((x) => x != null).length;
    return sec(`${h}<div class="bt-count"><p class="en-p">${fill(W.progressCard, { n, total: 10 })}</p>${tally(a)}</div><p class="en-p">${W.kept}</p><button type="button" class="en-secondary en-heavy" aria-haspopup="dialog">${W.resume}</button>${explainHTML(open)}`);
  }
  if (state === 'complete') return sec(`${h}${rowsHTML({ BODY: 67, FEELING: 50, MIND: 83 })}<div class="bt-lines"><p class="en-p">${W.overNo}</p></div><div class="bt-verbs"><button type="button" class="en-textbtn" aria-haspopup="dialog">${W.change}</button>${explainHTML(open)}</div>`);
  if (state === 'both') return sec(`${h}${rowsHTML({ BODY: 58, FEELING: 75, MIND: 42 })}<div class="bt-lines"><p class="en-p">${W.overYes}</p></div>${oldLines(false)}<div class="bt-verbs"><button type="button" class="en-textbtn" aria-haspopup="dialog">${W.change}</button>${explainHTML(open)}</div>`);
  if (state === 'past') return sec(`${h}${rowsHTML({ BODY: 63, FEELING: null, MIND: 100 })}${explainHTML(open)}`);
  if (state === 'old') return sec(oldLines(true), false);
  return '';
}
