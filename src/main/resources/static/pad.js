// Wspólny rysunek: kreski jako listy punktów 0–1000, wysyłane małymi porcjami.
import { html, useEffect, useRef, useState } from './vendor/preact-htm.js';

const INKS = ['#1b1712', '#d22b22', '#2450e6', '#1f9d4d', '#ffcb2e', '#ff7f1f', '#8a5a34'];
const NAMES = ['czarny', 'czerwony', 'niebieski', 'zielony', 'żółty', 'pomarańczowy', 'brązowy'];
const ERASER = 9, THIN = 10, ERASER_WIDTH = 60;

/** Stan rysunku poza Preactem, żeby kreski nie odświeżały całej strony. */
export const drawing = {
  turn: -1, rev: 0, strokes: [], onChange: null, onGap: null,
  reset(turn) { Object.assign(this, { turn, rev: 0, strokes: [] }); },
  receive(m) {
    if (m.turn !== this.turn) this.reset(m.turn);
    if (m.op === 'full') { this.strokes = m.strokes; this.rev = m.rev; return this.onChange?.(); }
    if (m.rev !== this.rev + 1) return this.onGap?.();
    this.rev = m.rev;
    if (m.op === 'draw') this.add(m.n, m.c, m.w, m.p); else this.remove(m.op);
  },
  add(fresh, c, w, p) {
    if (fresh) this.strokes.push({ c, w, p: [] });
    const s = this.strokes.at(-1), from = s.p.length;
    s.p.push(...p);
    this.onChange?.(s, from);
  },
  remove(op) { if (op === 'undo') this.strokes.pop(); else this.strokes = []; this.onChange?.(); },
};

function trace(ctx, s, from) {
  const k = ctx.canvas.width / 1000, p = s.p, i = Math.max(0, from - 2);
  ctx.strokeStyle = s.c === ERASER ? '#fff' : INKS[s.c] ?? INKS[0];
  ctx.lineWidth = s.w * k; ctx.lineCap = ctx.lineJoin = 'round';
  ctx.beginPath(); ctx.moveTo(p[i] * k, p[i + 1] * k); ctx.lineTo(p[i] * k, p[i + 1] * k);
  for (let j = i + 2; j < p.length; j += 2) ctx.lineTo(p[j] * k, p[j + 1] * k);
  ctx.stroke();
}

export function Pad({ turn, rev, draws, act }) {
  const canvas = useRef();
  const [ink, setInk] = useState(0);
  const tool = useRef(0); tool.current = ink;
  const doAct = useRef(act); doAct.current = act;

  useEffect(() => {
    const cv = canvas.current, ctx = cv.getContext('2d');
    if (drawing.turn !== turn) drawing.reset(turn);
    const redraw = () => { ctx.clearRect(0, 0, cv.width, cv.height); drawing.strokes.forEach(s => trace(ctx, s, 0)); };
    drawing.onChange = (s, from) => s ? trace(ctx, s, from) : redraw();
    drawing.onGap = () => doAct.current('sync');
    const size = new ResizeObserver(() => { cv.width = cv.height = Math.round(cv.clientWidth * Math.min(devicePixelRatio, 2)); redraw(); });
    size.observe(cv);
    // Rysujący wraca po odświeżeniu strony.
    if (draws && rev > 0 && !drawing.strokes.length) doAct.current('sync');
    return () => { size.disconnect(); drawing.onChange = drawing.onGap = null; };
  }, []);

  // Widz sprawdza, czy ma tyle samo kresek co serwer (np. po powrocie do gry).
  useEffect(() => { if (!draws && drawing.rev !== rev) doAct.current('sync'); }, [rev, turn]);

  useEffect(() => {
    if (!draws) return;
    const cv = canvas.current;
    let pointer = null, batch = [], fresh = false, last, timer;
    const point = e => { const b = cv.getBoundingClientRect(); return [e.clientX - b.left, e.clientY - b.top].map(v => Math.max(0, Math.min(1000, Math.round(v / b.width * 1000)))); };
    const look = () => tool.current === ERASER ? [ERASER, ERASER_WIDTH] : [tool.current, THIN];
    let style = look();
    const flush = () => {
      if (!batch.length) return;
      doAct.current('draw', { n: fresh, c: style[0], w: style[1], p: batch });
      batch = []; fresh = false;
    };
    const put = (p, start) => { if (!start && Math.hypot(p[0] - last[0], p[1] - last[1]) < 4) return; last = p; batch.push(...p); drawing.add(start, ...style, p); if (batch.length > 200) flush(); };
    const down = e => { if (pointer !== null) return; e.preventDefault(); pointer = e.pointerId; try { cv.setPointerCapture(pointer); } catch { /* starsza przeglądarka */ } style = look(); fresh = true; put(point(e), true); timer = setInterval(flush, 100); };
    const move = e => { if (e.pointerId !== pointer) return; for (const x of e.getCoalescedEvents?.().length ? e.getCoalescedEvents() : [e]) put(point(x)); };
    const up = e => { if (e.pointerId !== pointer) return; clearInterval(timer); flush(); pointer = null; };
    cv.addEventListener('pointerdown', down); cv.addEventListener('pointermove', move);
    for (const t of ['pointerup', 'pointercancel']) cv.addEventListener(t, up);
    return () => clearInterval(timer);
  }, []);

  const wipe = op => { if (act(op)) drawing.remove(op); };
  return html`<canvas ref=${canvas} class=${'pad' + (draws ? ' draws' : '')} role="img" aria-label=${draws ? 'Miejsce do rysowania' : 'Rysunek'}/>
    ${draws && html`<div class="inks">${INKS.map((c, i) => html`<button key=${c} style=${`--c:${c}`} aria-label=${NAMES[i]} aria-pressed=${ink === i} onClick=${() => setInk(i)}/>`)}
      <button style="--c:#fff" aria-label="gumka" aria-pressed=${ink === ERASER} onClick=${() => setInk(ERASER)}><svg viewBox="0 0 24 24" width="62%" aria-hidden="true"><path d="M3 15 14 4l7 7-9 9H7z" fill="#ffa3c4" stroke="#1b1712" stroke-width="2" stroke-linejoin="round"/><path d="m9 9 7 7" stroke="#1b1712" stroke-width="2"/></svg></button></div>
      <div class="row"><button onClick=${() => wipe('undo')}>Cofnij</button><button onClick=${() => wipe('clear')}>Wyczyść</button></div>`}`;
}
