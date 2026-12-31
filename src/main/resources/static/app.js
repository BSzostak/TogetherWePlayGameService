import { html, render, useState, useEffect, useRef } from './vendor/preact-htm.js';
import { connect, send, seat } from './net.js';
import { Pad, drawing } from './pad.js';

const GAMES = {
  guess: { name: 'Zgadnij, czym jestem', min: 2, desc: 'Jedna osoba opowiada, reszta pisze odpowiedzi' },
  impostor: { name: 'Impostor', min: 3, desc: 'Ktoś ma inne hasło. Kto?' },
  author: { name: 'Kto to napisał?', min: 3, desc: 'Anonimowe odpowiedzi, zgadujecie autorów' },
  draw: { name: 'Kalambury rysunkowe', min: 2, desc: 'Jedna osoba rysuje, reszta pisze, co to jest' },
  scale: { name: 'Mniej więcej', min: 2, desc: 'Większe czy mniejsze? Ustawcie obiekty w rzędzie' },
  bomb: { name: 'Tykająca bomba', min: 2, desc: 'Powiedz coś z kategorii i oddaj bombę, zanim wybuchnie' },
  five: { name: '5 sekund', min: 3, desc: 'Trzy rzeczy z kategorii, zanim minie czas' },
};

// --- ikony ---
function Bomb({ cls = '' }) {
  return html`<svg class=${cls} viewBox="0 0 52 52" aria-hidden="true"><path d="M33 15c2-7 8-8 11-4" fill="none" stroke="#c9a26b" stroke-width="3" stroke-linecap="round"/><path d="m45 3 1.5 4.500L51 6l-2.5 4 3 3.5-4.5-.5L45 17l-1.5-4-4.5.5 3-3.500L39 6l4.5 1.500z" fill="#ffcb2e"/><path d="m27 12 9 6-3 5-9-6z" fill="#8d8478"/><circle cx="22" cy="32" r="17" fill="#2b2b36" stroke="#8f8d9c" stroke-width="2"/><path d="M11 29a12 12 0 0 1 8-9" fill="none" stroke="#fff" stroke-width="3.5" stroke-linecap="round"/></svg>`;
}
// Ikony biorą kolor swojej gry z currentColor.
const icon = {
  guess: html`<svg viewBox="0 0 52 52" aria-hidden="true"><circle cx="26" cy="26" r="25" fill="currentColor"/><path d="M17 20a9 9 0 1 1 13 8c-3 1.6-4 3-4 6" fill="none" stroke="#0b0b0f" stroke-width="6" stroke-linecap="round"/><circle cx="26" cy="42" r="3.6" fill="#0b0b0f"/></svg>`,
  impostor: html`<svg viewBox="0 0 52 52" aria-hidden="true"><path d="M2 15c9 2 16 2 24-1 8 3 15 3 24 1 0 15-5 25-14 25-5 0-7-5-10-5s-5 5-10 5C7 40 2 30 2 15z" fill="currentColor"/><path d="M9 23c5-2 9-1 12 3-4 3-9 3-12-3zM43 23c-5-2-9-1-12 3 4 3 9 3 12-3z" fill="#0b0b0f"/></svg>`,
  author: html`<svg viewBox="0 0 52 52" aria-hidden="true"><path d="M4 48l4-14L36 6l10 10-28 28z" fill="currentColor"/><path d="M36 6l4-4 10 10-4 4z" fill="#fff"/><path d="M4 48l2-7 5 5z" fill="#fff"/></svg>`,
  draw: html`<svg viewBox="0 0 52 52" aria-hidden="true"><path d="M14 38h6l-4 12h-6zM32 38h6l4 12h-6z" fill="currentColor"/><path d="M4 6h44v32H4z" fill="#fff"/><path d="M10 30c5-16 10-16 12-6s7 6 9-3 6-8 10-6" fill="none" stroke="#6a2bc4" stroke-width="5" stroke-linecap="round"/></svg>`,
  scale: html`<svg viewBox="0 0 52 52" aria-hidden="true"><path d="M3 38h10v11H3zM21 25h10v24H21zM39 4h10v45H39z" fill="currentColor"/></svg>`,
  bomb: html`<${Bomb}/>`,
  five: html`<svg viewBox="0 0 52 52" aria-hidden="true"><path d="M21 1h10v7H21z" fill="currentColor"/><circle cx="26" cy="29" r="22" fill="currentColor"/><circle cx="26" cy="29" r="16" fill="#0b0b0f"/><path d="M26 29V13a16 16 0 0 1 14 24z" fill="#fff"/></svg>`,
};

const SPARKS = ['#ffcb2e', '#ff8fc0', '#5c95ff', '#1fd6c6', '#b184ff', '#ff8f33', '#b9f03e'];
/** Fajerwerki na ekranie startowym: rakieta leci w górę i rozpryskuje się na smugi. */
function HomeArt() {
  const ref = useRef(null);
  useEffect(() => {
    const cv = ref.current, ctx = cv.getContext('2d'), W = cv.width = 750, H = cv.height = 540;
    const rnd = n => { const x = Math.sin(n * 127.1) * 43758.5; return x - Math.floor(x); };
    const line = (x1, y1, x2, y2) => { ctx.beginPath(); ctx.moveTo(x1, y1); ctx.lineTo(x2, y2); ctx.stroke(); };
    const SLOTS = 5, LIFE = 4200;
    const paint = ms => {
      ctx.clearRect(0, 0, W, H); ctx.lineCap = 'round'; ctx.globalCompositeOperation = 'lighter';
      for (let k = 0; k < SLOTS; k++) {
        const time = ms / LIFE + k / SLOTS, n = Math.floor(time) * SLOTS + k, p = time % 1;
        const x = W * ([.24, .74, .46, .8, .3][k] + (rnd(n) - .5) * .12), y = 170 + rnd(n + 50) * 120, R = 140 + rnd(n + 90) * 90;
        const color = SPARKS[n % SPARKS.length], second = SPARKS[(n + 3) % SPARKS.length];
        if (p < .2) {
          const h = H - (H - y) * (1 - (1 - p / .2) ** 2);
          ctx.globalAlpha = .8; ctx.strokeStyle = color; ctx.lineWidth = 4; line(x, Math.min(H, h + 46), x, h);
          continue;
        }
        const q = (p - .2) / .8, out = 1 - (1 - q) ** 3, tail = Math.max(0, 1 - Math.min(1, 1 - q + .13 + q * .22) ** 3), drop = q * q * 46;
        ctx.globalAlpha = Math.min(1, (1 - q) * 2.2);
        for (let i = 0; i < 40; i++) {
          const inner = i % 2, a = i / 40 * 6.2832 + rnd(n), r = R * (inner ? .55 : .9 + rnd(n + i) * .2);
          ctx.strokeStyle = inner ? second : color; ctx.lineWidth = (inner ? 4 : 5.5) * (1 - q * .6);
          line(x + Math.cos(a) * r * tail, y + Math.sin(a) * r * tail + drop * .7, x + Math.cos(a) * r * out, y + Math.sin(a) * r * out + drop);
        }
      }
    };
    paint(1500);
    if (matchMedia('(prefers-reduced-motion:reduce)').matches) return;
    let raf, last = 0; const t0 = performance.now() - 1500;
    const loop = ms => { if (ms - last > 30) { last = ms; paint(ms - t0); } raf = requestAnimationFrame(loop); };
    raf = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(raf);
  }, []);
  return html`<canvas class="home-art" ref=${ref} aria-hidden="true"/>`;
}

// --- drobne części ---
const buzz = p => { try { navigator.vibrate?.(p); } catch { /* brak wibracji */ } };
let audio;
addEventListener('pointerdown', () => { try { audio ??= new AudioContext(); audio.resume(); } catch { /* bez dźwięku */ } });
function beep(freq, ms) {
  if (!audio || audio.state !== 'running') return;
  const o = audio.createOscillator(), g = audio.createGain();
  o.frequency.value = freq; o.type = 'square'; g.gain.value = .08;
  o.connect(g).connect(audio.destination); o.start(); o.stop(audio.currentTime + ms / 1000);
}

const Waiting = ({ children }) => html`<div class="waiting" role="status"><div class="dots"><i/><i/><i/></div><p>${children}</p></div>`;

/** Pole z przyciskiem; onSend zwraca false, gdy nie udało się wysłać (tekst wtedy zostaje). */
function SendBox({ id, label, button, max, onSend, big, initial = '' }) {
  const [text, setText] = useState(initial);
  const submit = e => { e.preventDefault(); const t = text.trim(); if (t && onSend(t) !== false && !big) setText(''); };
  const props = { id, value: text, maxlength: max, autocomplete: 'off', onInput: e => setText(e.target.value) };
  return html`<form class="stack" onSubmit=${submit}>
    <label for=${id}>${label}${big ? html`<textarea ...${props}/>` : html`<input type="text" enterkeyhint="send" ...${props}/>`}</label>
    <button class="main" disabled=${!text.trim()}>${button}</button></form>`;
}

function Confirm({ children, question, onYes, cls = '' }) {
  const [ask, setAsk] = useState(false);
  useEffect(() => { if (!ask) return; const t = setTimeout(() => setAsk(false), 4000); return () => clearTimeout(t); }, [ask]);
  return html`<button class=${cls} onClick=${() => { if (ask) { setAsk(false); onYes(); } else setAsk(true); }}>${ask ? question : children}</button>`;
}

/** Dla osoby z hasłem: kto odgadł na głos. Dwa dotknięcia, bo punktu nie da się cofnąć. */
const WhoGuessed = ({ s, turn, act }) => html`<section class="stack"><h3>Kto odgadł na głos?</h3>
  <div class="picks">${s.players.filter(p => p.id !== s.me).map(p => html`<${Confirm} key=${turn + p.id} cls="who" question=${`Punkt: ${p.name}?`} onYes=${() => act('awardPlayer', { id: p.id })}>${p.name}<//>`)}</div></section>`;

// --- start ---
function Home({ online, error }) {
  const fromLink = (new URLSearchParams(location.search).get('pokoj') || '').toUpperCase().slice(0, 4);
  const [name, setName] = useState(() => { try { return localStorage.getItem('domowka-imie') || ''; } catch { return ''; } });
  const [code, setCode] = useState(fromLink);
  const [joining, setJoining] = useState(!!fromLink);
  const go = e => {
    e.preventDefault();
    try { localStorage.setItem('domowka-imie', name.trim()); } catch { /* tryb prywatny */ }
    send(joining ? { t: 'join', code, name } : { t: 'create', name });
  };
  const ready = online && name.trim() && (!joining || code.length === 4);
  return html`<main class="home">
    <${HomeArt}/>
    <div class="center"><h1>Domówka</h1><p>Siedem gier na imprezę. Każdy gra na swoim telefonie.</p></div>
    <form class="stack" onSubmit=${go}>
      <label for="name">Twoje imię<input type="text" id="name" maxlength="16" autocomplete="given-name" value=${name} onInput=${e => setName(e.target.value)}/></label>
      ${joining && html`<label for="code">Kod pokoju<input type="text" id="code" class="code-input" maxlength="4" autocomplete="off" autocapitalize="characters" value=${code}
        onInput=${e => setCode(e.target.value = e.target.value.toUpperCase().replace(/[^A-Z]/g, ''))}/></label>`}
      ${error && html`<p role="alert" class="banner"><b>${error}</b></p>`}
      <button class="main" disabled=${!ready}>${joining ? 'Dołącz do pokoju' : 'Załóż pokój'}</button>
      <button type="button" class="link" onClick=${() => setJoining(!joining)}>${joining ? 'Załóż własny pokój' : 'Mam kod, chcę dołączyć'}</button>
    </form></main>`;
}

// --- poczekalnia ---
let info;
function useJoinUrl(code) {
  const [i, set] = useState(info);
  useEffect(() => { if (!info) fetch('api/info').then(r => r.json()).then(x => set(info = x)).catch(() => {}); }, []);
  const local = ['localhost', '127.0.0.1', '[::1]'].includes(location.hostname);
  const base = i?.publicUrl || (local ? i?.lanUrl : location.origin);
  return base ? `${base}/?pokoj=${code}` : null;
}

function Ticket({ code }) {
  const url = useJoinUrl(code);
  return html`<section class="card stack">
    <div class="ticket"><div><p>Kod pokoju</p><div class="code">${code}</div></div>
      ${url && html`<img alt="Kod QR do pokoju" src=${'api/qr?d=' + encodeURIComponent(url)}/>`}</div>
    ${url && html`<p class="small">Zeskanujcie kod aparatem albo wejdźcie na <span class="url">${url.replace(/^https?:\/\//, '').replace(/\/\?.*/, '')}</span></p>`}</section>`;
}

function Theme({ s, act }) {
  const [text, setText] = useState(s.theme);
  const saved = text.trim() === s.theme;
  return html`<form class="stack" onSubmit=${e => { e.preventDefault(); act('options', { theme: text }); setText(text.trim()); }}>
    <label for="theme">Temat haseł (nieobowiązkowo)
      <input type="text" id="theme" maxlength="200" autocomplete="off" placeholder="np. sylwester, lata 90., góry" value=${text} onInput=${e => setText(e.target.value)}/></label>
    <p class="small">Model AI nawiąże do tematu. Tekst trafia do dostawcy modelu, więc bez prywatnych szczegółów.</p>
    ${!saved && html`<button>Zapisz temat</button>`}</form>`;
}

function Lobby({ s, act, host }) {
  const n = s.players.length;
  return html`
    ${s.players.some(p => p.score > 0) && html`<section class="card"><h2 style="margin-bottom:10px">Wyniki</h2><${Table} s=${s}/></section>`}
    <${Ticket} code=${s.code}/>
    <section class="stack"><h3>W pokoju: ${n}</h3>
      <ul class="people">${s.players.map(p => html`<li key=${p.id} class=${p.online ? '' : 'off'}>${p.name}${p.id === s.host ? ' (prowadzi)' : ''}</li>`)}</ul></section>
    ${host ? html`<section class="stack"><h2>W co gramy?</h2>
      <div class="games">${Object.entries(GAMES).map(([id, g]) => html`<button key=${id} disabled=${n < g.min} style=${`--c:var(--${id})`} onClick=${() => act('start', { game: id })}>
        ${icon[id]}<span>${g.name}<small>${n < g.min ? `Potrzeba ${g.min} osób` : g.desc}</small></span></button>`)}</div></section>
      <section class="card stack"><h3>Ustawienia</h3>
        ${s.aiEnabled ? html`<${Theme} s=${s} act=${act}/>` : html`<p><b>AI jest wyłączone.</b> Hasła i pytania będą z krótkiej listy zapasowej. Żeby je włączyć, wpisz darmowy klucz w pliku ai.properties i uruchom serwer ponownie.</p>`}
        <label class="check" for="knows"><input type="checkbox" id="knows" checked=${s.impostorKnows} onChange=${e => act('options', { impostorKnows: e.target.checked })}/>Impostor wie, że nim jest</label></section>`
      : html`<section class="card waiting"><h2>Zaraz zaczynamy</h2><p>${s.players.find(p => p.id === s.host)?.name} wybiera grę.</p></section>`}`;
}

// --- Zgadnij, czym jestem ---
function Guess({ s, g, act, who }) {
  const tells = g.teller === s.me;
  const last = g.last && html`<p class="banner">${g.last.winner ? html`<b>${g.last.winner}</b> zdobywa punkt. ` : 'Nikt nie zgadł. '}Hasło: <b>${g.last.word}</b> (opowiada ${g.last.teller})</p>`;
  if (!tells) return html`${last}
    <h1>Czym jest ${who(g.teller)}?</h1>
    ${g.loading ? html`<${Waiting}>AI wymyśla hasło…<//>` : html`<p>Zgaduj na głos albo wpisuj odpowiedzi, ile chcesz. Wpisane widzi tylko ${who(g.teller)}.</p>
      <${SendBox} key=${g.turn} id="answer" label="Twoja odpowiedź" button="Wyślij" max="80" onSend=${text => act('answer', { text })}/>
      ${g.answers.length > 0 && html`<ul class="sent" aria-label="Wysłane odpowiedzi">${g.answers.slice().reverse().map(a => html`<li key=${a.id}>${a.text}</li>`)}</ul>`}`}`;
  return html`${last}
    <h2>Opowiadasz Ty</h2>
    ${g.loading ? html`<div class="card"><${Waiting}>AI wymyśla hasło…<//></div>` : html`
      <div class="word"><span>${g.category}</span><strong>${g.word}</strong></div>
      <p>Opowiadaj tak, żeby zgadli, ale nie mów hasła. Gdy ktoś odgadnie, dotknij jego imienia.</p>
      <${WhoGuessed} s=${s} turn=${g.turn} act=${act}/>
      <div class="row"><button disabled=${g.answers.length > 0} onClick=${() => act('swap')}>Inne hasło</button><${Confirm} key=${g.turn} question="Na pewno?" onYes=${() => act('skip')}>Nikt nie zgadł<//></div>
      <section aria-live="polite"><h3 style="margin-bottom:10px">Odpowiedzi z telefonów</h3>
      ${g.answers.length ? html`<ul class="answers">${g.answers.slice().reverse().map(a => html`<li key=${a.id} class=${a.close ? 'close' : ''}><div><b>${a.text}</b>${a.name}</div><button onClick=${() => act('award', { id: a.id })}>Punkt</button></li>`)}</ul>` : html`<p>Jeszcze nic nie przyszło.</p>`}</section>`}`;
}

// --- Impostor ---
function SecretWord({ word, note }) {
  const [show, setShow] = useState(false);
  return html`<button class="word" aria-pressed=${show} onClick=${() => setShow(!show)}>
    ${show ? html`<span>Twoje hasło</span><strong>${word}</strong><span>${note}</span><span class="small">Dotknij, żeby ukryć</span>` : html`<strong>Twoje hasło</strong><span>Dotknij, żeby zobaczyć. Zasłoń ekran.</span>`}</button>`;
}

function Impostor({ s, g, act, host, who }) {
  if (g.revealed) return html`
    <h1>${g.caught ? 'Impostor złapany!' : 'Impostor uciekł!'}</h1>
    <div class="word"><span>Impostor to</span><strong>${g.impostorName}</strong></div>
    <section class="card stack"><p>Hasło impostora: <b>${g.odd}</b></p><p>Hasło reszty: <b>${g.common}</b></p>
      <p>${g.caught ? 'Punkt dla każdego, kto dobrze wskazał.' : ''} ${g.survived > 0 ? `Punkty impostora za przetrwane rundy: ${g.survived}.` : ''}</p></section>
    ${g.lastVote && html`<${Votes} v=${g.lastVote}/>`}
    ${host ? html`<button class="main" onClick=${() => act('next')}>Następny impostor</button>` : html`<p class="center">${who(s.host)} zaczyna następne rozdanie.</p>`}`;
  if (g.loading) return html`<h1>Runda 1</h1><${Waiting}>AI wymyśla parę podobnych haseł…<//>`;
  const missing = g.dealt.filter(id => !g.voted.includes(id));
  return html`
    ${g.lastVote && html`<div class="banner stack"><p><b>${g.lastVote.accused ? `${g.lastVote.accused} to nie impostor.` : 'Remis, nikt nie został wskazany.'}</b> Gracie dalej z tymi samymi hasłami.</p><${Votes} v=${g.lastVote}/></div>`}
    <h1>Runda ${g.round}</h1>
    ${g.plays ? html`<${SecretWord} key=${g.word} word=${g.word} note=${g.impostor === true ? 'Jesteś impostorem! Reszta ma inne hasło.' : g.impostor === false ? 'Nie jesteś impostorem.' : 'Czy inni mają to samo?'}/>`
      : html`<p class="banner">To rozdanie już trwa. Dostaniesz hasło w następnym.</p>`}
    <p>Zaczyna <b>${who(g.starter)}</b>. Każdy po kolei mówi jedno zdanie o swoim haśle. Potem głosujcie.</p>
    ${g.plays && html`<section class="stack"><h3>Kto jest impostorem?</h3>
      <div class="picks">${g.dealt.filter(id => id !== s.me).map(id => html`<button key=${id} aria-pressed=${g.myVote === id} onClick=${() => act('vote', { id })}>${who(id)}${g.voted.includes(id) && html`<i>ma głos</i>`}</button>`)}</div></section>`}
    <p>${g.voted.length === 0 ? 'Nikt jeszcze nie zagłosował.' : `Oddane głosy: ${g.voted.length} z ${g.dealt.length}. Czekamy na: ${missing.map(who).join(', ')}.`}</p>
    ${host && html`<div class="row"><${Confirm} key=${'c' + g.turn} question="Policzyć teraz?" onYes=${() => act('closeVote')}>Policz głosy<//><${Confirm} key=${'g' + g.turn} question="Na pewno?" onYes=${() => act('giveUp')}>Ujawnij impostora<//></div>`}`;
}
const Votes = ({ v }) => html`<ul class="sent small">${v.votes.map(x => html`<li>${x.from} na ${x.to}</li>`)}</ul>`;

// --- Kto to napisał? ---
function Author({ s, g, act, host, who }) {
  const [edit, setEdit] = useState(false);
  const [own, setOwn] = useState(false);
  useEffect(() => { setEdit(false); setOwn(false); }, [g.turn]);
  if (g.phase === 'write') {
    if (g.loading) return html`<h1>Kto to napisał?</h1><${Waiting}>AI wymyśla pytanie…<//>`;
    const missing = s.players.filter(p => !g.done.includes(p.id));
    return html`<div class="quote">${g.question}</div>
      ${g.mine && !edit ? html`<section class="card stack"><p>Twoja odpowiedź:</p><h3>${g.mine}</h3><button onClick=${() => setEdit(true)}>Popraw</button></section>`
        : html`<${SendBox} key=${g.turn} id="write" big initial=${g.mine || ''} label="Twoja odpowiedź (anonimowa)" button="Gotowe" max="200" onSend=${text => { if (act('write', { text })) setEdit(false); }}/>`}
      <p>Odpowiedzi: ${g.done.length} z ${s.players.length}. Czekamy na: ${missing.map(p => p.name).join(', ')}.</p>
      ${host && html`<div class="row wrap"><button disabled=${g.done.length < 3} onClick=${() => act('close')}>Zgadujmy już</button><button onClick=${() => act('newQuestion')}>Inne pytanie</button><button onClick=${() => setOwn(!own)}>Własne pytanie</button></div>
        ${own && html`<${SendBox} id="own" label="Twoje pytanie" button="Zadaj to pytanie" max="160" onSend=${text => act('newQuestion', { text })}/>`}`}`;
  }
  const head = html`<p>${g.question}</p><div class="card stack"><p class="small">Odpowiedź ${g.number} z ${g.total}</p><div class="quote">${g.answer}</div></div>`;
  if (g.phase === 'reveal') return html`${head}
    <h1>To ${g.authorName}!</h1>
    <ul class="people">${g.results.map(r => html`<li class=${r.ok ? 'ok' : ''}>${r.from}: ${r.to}${r.ok ? ' +1' : ''}</li>`)}</ul>
    ${!g.results.some(r => r.ok) && html`<p class="banner"><b>Nikt nie zgadł. ${g.authorName} dostaje 2 punkty.</b></p>`}
    ${host ? html`<button class="main" onClick=${() => act('next')}>${g.number < g.total ? 'Następna odpowiedź' : 'Nowe pytanie'}</button>` : html`<p class="center">${who(s.host)} przechodzi dalej.</p>`}`;
  return html`${head}
    <section class="stack"><h2>Kto to napisał?</h2>
      ${g.own && html`<p class="banner">To Twoja odpowiedź. Kliknij kogoś dla niepoznaki, bez punktów.</p>`}
      <div class="picks">${g.authors.map(id => html`<button key=${id} aria-pressed=${g.myGuess === id} onClick=${() => act('guess', { id })}>${who(id)}</button>`)}</div>
      <p>Głosy: ${g.votes} z ${g.needed}</p>
      ${host && html`<${Confirm} key=${g.turn} question="Pokazać autora?" onYes=${() => act('close')}>Nie czekaj na resztę<//>`}</section>`;
}

// --- 5 sekund ---
function Clock({ ms }) {
  const end = useRef(performance.now() + ms);
  const [left, setLeft] = useState(ms);
  useEffect(() => {
    let raf, sec = Math.ceil(ms / 1000);
    const tick = () => {
      const l = Math.max(0, end.current - performance.now());
      setLeft(l);
      if (Math.ceil(l / 1000) < sec) { sec = Math.ceil(l / 1000); if (sec) beep(660, 80); else { beep(220, 600); buzz([200, 80, 200]); } }
      if (l > 0) raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, []);
  return html`<div class="clock" role="timer">${Math.ceil(left / 1000)}</div><div class="bar"><i style=${`width:${left / 50}%`}/></div>`;
}

function Five({ s, g, act, host, who }) {
  const mine = g.active === s.me, reads = g.reader === s.me;
  if (g.phase === 'count') return html`<div class="quote center">Wymień 3 ${g.category}</div><${Clock} key=${g.turn} ms=${g.msLeft}/><h2 class="center">${mine ? 'Mów!' : `Odpowiada ${who(g.active)}`}</h2>`;
  if (g.phase === 'judge') return html`<h1>Czas minął!</h1><div class="card"><p>Wymień 3</p><div class="quote">${g.category}</div></div>
    ${mine ? html`<${Waiting}>Reszta ocenia Twoją odpowiedź: ${g.votes} z ${g.needed}<//>` : html`<h2>Czy ${who(g.active)} wymienia 3 rzeczy na czas?</h2>
      <div class="picks"><button aria-pressed=${g.myVote === true} onClick=${() => act('judge', { ok: true })}>Tak, punkt</button><button aria-pressed=${g.myVote === false} onClick=${() => act('judge', { ok: false })}>Nie</button></div><p>Głosy: ${g.votes} z ${g.needed}</p>`}
    ${host && html`<${Confirm} key=${g.turn} question="Policzyć teraz?" onYes=${() => act('closeVote')}>Nie czekaj na resztę<//>`}`;
  return html`
    ${g.last && html`<p class="banner"><b>${g.last.name}: ${g.last.ok ? 'zaliczone, +1' : 'bez punktu'}</b> (${g.last.yes} na tak, ${g.last.no} na nie)</p>`}
    <h1>${mine ? 'Teraz Ty!' : `Teraz ${who(g.active)}`}</h1>
    ${reads ? (g.loading ? html`<${Waiting}>AI wymyśla kategorię…<//>` : html`<p>Przeczytaj na głos i od razu włącz czas:</p>
      <div class="card"><p>Wymień 3</p><div class="quote">${g.category}</div></div>
      <button class="main" onClick=${() => act('go')}>Start, 5 sekund</button><button onClick=${() => act('swap')}>Inna kategoria</button>`)
      : html`<div class="card waiting"><p>${mine ? html`<b>${who(g.reader)}</b> przeczyta Ci kategorię. Po starcie masz 5 sekund na 3 rzeczy.` : html`Kategorię czyta <b>${who(g.reader)}</b>.`}</p></div>`}
    ${host && html`<${Confirm} key=${g.turn} question="Pominąć tę osobę?" onYes=${() => act('skip')}>Pomiń kolejkę<//>`}`;
}

// --- Kalambury rysunkowe ---
function Countdown({ ms }) {
  const end = useRef(performance.now() + ms);
  const [left, setLeft] = useState(ms);
  useEffect(() => {
    let last = 99;
    const t = setInterval(() => {
      const l = Math.max(0, end.current - performance.now()), sec = Math.ceil(l / 1000);
      setLeft(l);
      if (sec < last && sec <= 5 && sec > 0) beep(660, 60);
      last = sec;
    }, 200);
    return () => clearInterval(t);
  }, []);
  const sec = Math.ceil(left / 1000);
  return html`<b class="time" role="timer">${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}</b>`;
}

function Draw({ s, g, act, host, who }) {
  const draws = g.drawer === s.me;
  const answers = g.answers.slice().reverse();
  if (g.phase === 'draw') return html`
    <div class="row"><div>${draws ? html`<p class="small">Rysujesz</p><h2>${g.word}</h2>` : html`<p class="small">Rysuje ${who(g.drawer)}. Kategoria: ${g.category}</p><h2>Co to jest?</h2>`}</div><div class="fit"><${Countdown} key=${g.turn} ms=${g.msLeft}/></div></div>
    <${Pad} key=${g.turn} turn=${g.turn} rev=${g.rev} draws=${draws} act=${act}/>
    ${!draws && html`<${SendBox} key=${g.turn} id="answer" label="Zgaduj na głos albo wpisz odpowiedź" button="Wyślij" max="60" onSend=${text => act('answer', { text })}/>`}
    ${draws ? html`<${WhoGuessed} s=${s} turn=${g.turn} act=${act}/>
      <p>Rysuj bez liter i cyfr. Dobrą odpowiedź wpisaną na telefonie gra rozpozna sama.</p>
      ${answers.length > 0 && html`<ul class="answers">${answers.map(a => html`<li key=${a.id}><div><b>${a.text}</b>${a.name}</div><button onClick=${() => act('award', { id: a.id })}>Punkt</button></li>`)}</ul>`}`
      : answers.length > 0 && html`<ul class="sent" aria-label="Błędne odpowiedzi">${answers.map(a => html`<li key=${a.id}>${a.name}: ${a.text}</li>`)}</ul>`}
    ${(draws || host) && html`<${Confirm} key=${'s' + g.turn} question="Na pewno?" onYes=${() => act('skip')}>${draws ? 'Poddaję się' : 'Pomiń kolejkę'}<//>`}`;
  return html`
    ${g.last && html`<p class="banner">${g.last.winner ? html`<b>${g.last.winner}</b> zgaduje: <b>${g.last.word}</b>. Po punkcie dla ${g.last.winner} i ${g.last.drawer}.` : html`Nikt nie zgadł. To było: <b>${g.last.word}</b>.`}</p>`}
    <h1>${draws ? 'Rysujesz Ty!' : `Rysuje ${who(g.drawer)}`}</h1>
    ${draws ? (g.loading ? html`<div class="card"><${Waiting}>AI wymyśla hasło…<//></div>` : html`
      <div class="word"><span>${g.category}</span><strong>${g.word}</strong></div>
      <p>Zasłoń ekran. Po starcie masz półtorej minuty.</p>
      <button class="main" onClick=${() => act('go')}>Zaczynam rysować</button><button onClick=${() => act('swap')}>Inne hasło</button>`)
      : html`<div class="card waiting"><p>Zaraz zobaczysz rysunek na swoim telefonie. Kto pierwszy odgadnie, dostaje punkt.</p></div>`}
    ${!draws && host && html`<${Confirm} key=${'s' + g.turn} question="Pominąć tę osobę?" onYes=${() => act('skip')}>Pomiń kolejkę<//>`}`;
}

// --- Mniej więcej ---
const number = n => new Intl.NumberFormat('pl-PL', { maximumFractionDigits: n < 1 ? 3 : n < 100 ? 1 : 0 }).format(n);

function Scale({ s, g, act, host, who }) {
  if (g.loading) return html`<h1>Mniej więcej</h1><${Waiting}>AI wymyśla obiekty do porównania…<//>`;
  const revealed = g.phase === 'reveal';
  const missing = s.players.filter(p => !g.done.includes(p.id));
  const slot = i => {
    const label = i === 0 ? 'Mniej niż wszystko' : i === g.line.length ? 'Więcej niż wszystko' : 'Między nimi';
    return html`<li key=${'s' + i}><button class="slot" aria-pressed=${g.mine === i} onClick=${() => act('place', { slot: i })}>${g.mine === i ? g.object : label}</button></li>`;
  };
  const rows = [];
  g.line.forEach((o, i) => {
    if (!revealed) rows.push(slot(i));
    rows.push(html`<li key=${o.name} class=${'thing' + (revealed && i === g.slot ? ' new' : '')}><span>${o.name}</span><b>${number(o.value)} ${g.unit}</b></li>`);
  });
  if (!revealed) rows.push(slot(g.line.length));
  return html`
    <div><p>${g.trait}? Ustawcie od najmniejszej wartości.</p><h1>${g.object}</h1></div>
    ${revealed && html`<p class="banner"><b>${g.ok ? 'Masz to! +1' : 'Tym razem nie.'}</b> ${g.right.length ? `Dobrze: ${g.right.join(', ')}.` : 'Nikt nie trafił.'}</p>`}
    ${revealed && host && html`<button class="main" onClick=${() => act('next')}>Następny obiekt</button>`}
    ${revealed && !host && html`<p>${who(s.host)} przechodzi dalej.</p>`}
    <ol class="line">${rows}</ol>
    ${!revealed && html`<p>Wstaw obiekt w dobre miejsce. ${missing.length ? `Czekamy na: ${missing.map(p => p.name).join(', ')}.` : ''}</p>`}
    ${host && html`<div class="row wrap">${!revealed && html`<${Confirm} key=${'c' + g.turn} question="Pokazać wynik?" onYes=${() => act('close')}>Nie czekaj na resztę<//>`}<${Confirm} key=${'n' + g.turn} question="Na pewno?" onYes=${() => act('newSeries')}>Inny temat<//></div>`}
    ${g.fromAi && html`<p class="small">Liczby podaje AI, więc mogą być przybliżone.</p>`}`;
}

// --- Tykająca bomba ---
/** Tyka coraz szybciej według czasu, który minął. Nie zdradza, ile zostało, bo tego telefon nie wie. */
function useTicking(elapsed, loud) {
  const start = useRef(performance.now() - elapsed);
  useEffect(() => {
    let t;
    const tick = () => {
      const s = (performance.now() - start.current) / 1000;
      if (loud) { beep(s * 10 % 2 < 1 ? 880 : 740, 40); buzz(30); }
      t = setTimeout(tick, Math.max(180, 900 - s * 13));
    };
    tick();
    return () => clearTimeout(t);
  }, [loud]);
}

function Ticking({ g, act, host, who, mine }) {
  useTicking(g.elapsedMs, mine);
  const pass = () => act('pass', { from: g.holder });
  return html`
    <div class="center"><p>Kategoria</p><div class="quote">${g.category}</div></div>
    <${Bomb} cls=${'bomb' + (mine ? ' mine' : '')}/>
    ${mine ? html`<h1 class="center">Masz bombę!</h1><button class="main huge" onClick=${pass}>Dalej, do: ${who(g.nextUp)}</button><p class="center">Powiedz na głos jedną rzecz, której jeszcze nie było, i dotknij.</p>`
      : html`<h1 class="center">Bombę ma ${who(g.holder)}</h1><p class="center">Następna osoba: <b>${who(g.nextUp)}</b>. Gdy odpowiedź nie pasuje albo już była, protestujcie na głos.</p>
        ${host && html`<${Confirm} key=${g.holder} question="Przekazać za tę osobę?" onYes=${pass}>Przekaż za: ${who(g.holder)}<//>`}`}`;
}

function BombView({ s, g, act, host, who }) {
  const mine = g.holder === s.me;
  useEffect(() => { if (g.phase === 'boom') { beep(90, 900); buzz([400, 80, 400]); } }, [g.phase]);
  if (g.phase === 'tick') return html`<${Ticking} g=${g} act=${act} host=${host} who=${who} mine=${mine}/>`;
  if (g.phase === 'boom') return html`<h1 class="boom">Bum!</h1>
    <h2 class="center">${mine ? 'Bomba wybuchła u Ciebie.' : `Bomba wybuchła: ${who(g.holder)}.`}</h2>
    <p class="center">Wszyscy pozostali dostają po punkcie. Kategoria: ${g.category}.</p>
    ${mine || host ? html`<button class="main" onClick=${() => act('next')}>Następna runda</button>` : html`<p class="center">Następną rundę zaczyna ${who(g.holder)}.</p>`}`;
  return html`<h1>${mine ? 'Odpalasz Ty!' : `Odpala ${who(g.holder)}`}</h1>
    ${mine ? (g.loading ? html`<div class="card"><${Waiting}>AI wymyśla kategorię…<//></div>` : html`
      <div class="card"><p>Kategoria</p><div class="quote">${g.category}</div></div>
      <p>Przeczytaj na głos i odpal bombę. Wybuchnie po 20–60 sekundach, nikt nie wie kiedy.</p>
      <button class="main" onClick=${() => act('go')}>Odpal bombę</button><button onClick=${() => act('swap')}>Inna kategoria</button>`)
      : html`<${Bomb} cls="bomb"/><p class="center">Gdy dostaniesz bombę, powiedz jedną rzecz z kategorii i podaj ją dalej. Kolejność jest taka jak w pokoju.</p>`}
    ${host && !mine && html`<${Confirm} key=${g.turn} question="Pominąć tę osobę?" onYes=${() => act('skip')}>Pomiń kolejkę<//>`}`;
}

const VIEWS = { bomb: BombView, guess: Guess, impostor: Impostor, author: Author, five: Five, draw: Draw, scale: Scale };

// --- wyniki i gracze ---
/** Gracze od najlepszego, z miejscem; remis to to samo miejsce. */
const ranking = players => players.slice().sort((a, b) => b.score - a.score)
  .map(p => ({ ...p, place: 1 + players.filter(o => o.score > p.score).length }));

/** Pasek wyników, zawsze na ekranie. */
const ScoreStrip = ({ s, open }) => html`<button class="strip" aria-label="Pokaż tabelę wyników" onClick=${open}>
  ${ranking(s.players).map(p => html`<span key=${p.id} class=${p.id === s.me ? 'me' : ''}>${p.place}. ${p.name} <b>${p.score}</b></span>`)}</button>`;

const Table = ({ s, extra }) => html`<ol class="score">${ranking(s.players).map(p => html`<li key=${p.id} class=${p.score > 0 && p.place === 1 ? 'first' : ''}>
  <i>${p.place}.</i><span>${p.name}${p.id === s.me ? ' (Ty)' : ''}${p.online ? '' : ', rozłączony telefon'}</span>${extra?.(p)}<b>${p.score}</b></li>`)}</ol>`;

function Scores({ s, act, host, close }) {
  return html`<section class="card"><h2 style="margin-bottom:10px">Wyniki</h2>
    <${Table} s=${s} extra=${p => host && p.id !== s.me && html`<${Confirm} question="Usunąć?" onYes=${() => act('kick', { id: p.id })}>Usuń<//>`}/></section>
    ${s.game && html`<${Ticket} code=${s.code}/>`}
    <div class="stack">
      ${host && s.game && html`<${Confirm} cls="main" question="Zakończyć tę grę?" onYes=${() => { act('endGame'); close(); }}>Zakończ i wybierz inną grę<//>`}
      ${host && html`<${Confirm} question="Wyzerować wszystkim?" onYes=${() => act('resetScores')}>Wyzeruj punkty<//>`}
      <${Confirm} question="Na pewno wyjść?" onYes=${() => act('leave')}>Wyjdź z pokoju<//></div>`;
}

// --- całość ---
function App() {
  const [online, setOnline] = useState(false);
  const [s, setS] = useState(null);
  const [error, setError] = useState('');
  const [toast, setToast] = useState('');
  const [panel, setPanel] = useState(false);
  const [replaced, setReplaced] = useState(false);
  const [restoring, setRestoring] = useState(() => {
    // Link do innego pokoju wygrywa z zapamiętanym miejscem.
    const wanted = new URLSearchParams(location.search).get('pokoj')?.toUpperCase();
    if (wanted && seat.get() && seat.get().code !== wanted) seat.set(null);
    return !!seat.get();
  });
  // Uśpiony darmowy serwer budzi się około minuty.
  const [waking, setWaking] = useState(false);
  useEffect(() => { setWaking(false); if (online) return; const t = setTimeout(() => setWaking(true), 7000); return () => clearTimeout(t); }, [online]);
  const notice = useRef(null);

  useEffect(() => connect({
    status: setOnline,
    message: m => {
      if (m.t === 'draw') drawing.receive(m);
      else if (m.t === 'state') {
        if (notice.current !== null && m.noticeId > notice.current) setToast(m.notice);
        notice.current = m.noticeId;
        setRestoring(false); setError(''); setS(m);
      } else if (m.t === 'error') { setError(m.msg); setToast(m.msg); }
      else if (m.t === 'gone') { history.replaceState(null, '', location.pathname); notice.current = null; setRestoring(false); setPanel(false); setS(null); setError(m.msg); }
      else if (m.t === 'replaced') setReplaced(true);
    },
  }), []);
  useEffect(() => { if (!toast) return; const t = setTimeout(() => setToast(''), 4000); return () => clearTimeout(t); }, [toast]);

  const game = s?.game;
  useEffect(() => {
    document.body.dataset.game = game || '';
    document.querySelector('meta[name=theme-color]').content = getComputedStyle(document.body).getPropertyValue('--black').trim();
    scrollTo(0, 0);
  }, [game, s?.g?.phase]);
  const myTurn = s?.g && (s.g.teller === s.me || s.g.active === s.me || s.g.drawer === s.me || s.g.phase === 'ready' && s.g.holder === s.me);
  useEffect(() => { if (myTurn) buzz(150); }, [myTurn]);
  // Blokada wygaszania działa tylko przez https; w sieci domowej telefon po prostu wróci do gry po odblokowaniu.
  useEffect(() => {
    if (!game || !navigator.wakeLock) return;
    let lock; const hold = () => { if (document.visibilityState === 'visible') navigator.wakeLock.request('screen').then(l => lock = l).catch(() => {}); };
    hold(); document.addEventListener('visibilitychange', hold);
    return () => { document.removeEventListener('visibilitychange', hold); lock?.release(); };
  }, [game]);

  if (replaced) return html`<main><h1>Grasz w innej karcie</h1><p>Ten pokój jest otwarty w innej karcie przeglądarki.</p><button class="main" onClick=${() => location.reload()}>Graj tutaj</button></main>`;
  if (restoring) return html`<main><${Waiting}>${waking ? 'Budzę serwer, to trwa około minuty. Punkty są zapisane.' : 'Wracam do pokoju…'}<//></main>`;
  if (!s) return html`<${Home} online=${online} error=${error}/>`;

  const act = (a, data = {}) => {
    const ok = online && send({ t: 'act', a, turn: s.g?.turn, ...data });
    if (!ok) setToast('Brak połączenia, spróbuj za chwilę.');
    return ok;
  };
  const host = s.host === s.me;
  const who = id => s.players.find(p => p.id === id)?.name ?? '?';
  const View = VIEWS[game];
  return html`
    ${!online && html`<div class="offline" role="status">${waking ? 'Budzę serwer, to trwa około minuty. Punkty są zapisane.' : 'Łączę ponownie…'}</div>`}
    <main>
      <header class="top"><b>${game ? GAMES[game].name : 'Domówka'}</b><button aria-expanded=${panel} onClick=${() => setPanel(!panel)}>${panel ? 'Wróć' : 'Menu'}</button></header>
      ${game && !panel && html`<${ScoreStrip} s=${s} open=${() => setPanel(true)}/>`}
      ${s.canClaimHost && html`<div class="banner row wrap"><span>${who(s.host)} (prowadzi) ma rozłączony telefon.</span><button class="fit" onClick=${() => act('claimHost')}>Przejmij prowadzenie</button></div>`}
      ${panel ? html`<${Scores} s=${s} act=${act} host=${host} close=${() => setPanel(false)}/>`
        : View ? html`<${View} key=${game} s=${s} g=${s.g} act=${act} host=${host} who=${who}/>
          ${s.aiEnabled && !s.g.loading && !s.g.fromAi && html`<p class="small push">AI chwilowo nie odpowiada, to pozycja z listy zapasowej.</p>`}`
        : html`<${Lobby} s=${s} act=${act} host=${host}/>`}
    </main>
    ${toast && html`<div class="toast" role="alert">${toast}</div>`}`;
}

render(html`<${App}/>`, document.getElementById('app'));
