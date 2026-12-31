// Połączenie z serwerem: samo wraca po zablokowaniu telefonu lub zerwaniu sieci.
const KEY = 'domowka-miejsce', SAVE = 'domowka-zapis';
let ws, handlers, retry = 0, timer, lastPong = 0, stopped = false;

const read = () => { try { return JSON.parse(localStorage.getItem(KEY)); } catch { return null; } };
export const seat = {
  get: read,
  set: s => { try { s ? localStorage.setItem(KEY, JSON.stringify(s)) : (localStorage.removeItem(KEY), localStorage.removeItem(SAVE)); } catch { /* tryb prywatny */ } },
};

// Zaszyfrowany stan pokoju. Gdy serwer zaśnie i wszystko zapomni, oddajemy mu go przy powrocie.
const save = {
  get: () => { try { return localStorage.getItem(SAVE) || undefined; } catch { return undefined; } },
  set: s => { try { localStorage.setItem(SAVE, s); } catch { /* tryb prywatny */ } },
};

export function send(msg) {
  if (ws?.readyState === 1) { ws.send(JSON.stringify(msg)); return true; }
  return false;
}

export function connect(h) {
  handlers = h;
  open();
  setInterval(() => {
    if (ws?.readyState !== 1) return;
    if (Date.now() - lastPong > 35000) return reopen();
    send({ t: 'ping' });
  }, 12000);
  const wake = () => { if (document.visibilityState === 'visible' && !stopped) check(); };
  document.addEventListener('visibilitychange', wake);
  addEventListener('online', wake);
  addEventListener('pageshow', wake);
}

// Po odblokowaniu telefonu gniazdo bywa martwe, choć wygląda na otwarte.
function check() {
  if (ws?.readyState !== 1) return reopen();
  const asked = Date.now();
  send({ t: 'ping' });
  setTimeout(() => { if (lastPong < asked) reopen(); }, 2000);
}

function reopen() {
  clearTimeout(timer);
  if (ws) { ws.onclose = ws.onmessage = ws.onopen = null; try { ws.close(); } catch { /* już zamknięte */ } }
  open();
}

function open() {
  if (stopped) return;
  handlers.status(false);
  const sock = ws = new WebSocket((location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws');
  // Telefon bez sieci potrafi wisieć na łączeniu bardzo długo.
  const giveUp = setTimeout(() => { if (sock === ws && sock.readyState === 0) reopen(); }, 6000);
  ws.onopen = () => {
    clearTimeout(giveUp);
    retry = 0; lastPong = Date.now();
    const s = seat.get();
    if (s) send({ t: 'resume', ...s, save: save.get() });
    handlers.status(true);
  };
  ws.onmessage = e => {
    lastPong = Date.now();
    const m = JSON.parse(e.data);
    if (m.t === 'pong') return;
    if (m.t === 'save') return save.set(m.save);
    if (m.t === 'joined') seat.set({ code: m.code, token: m.token });
    if (m.t === 'gone') seat.set(null);
    if (m.t === 'replaced') stopped = true;
    handlers.message(m);
  };
  ws.onclose = () => {
    clearTimeout(giveUp);
    handlers.status(false);
    timer = setTimeout(open, Math.min(500 * 2 ** retry++, 5000));
  };
}
