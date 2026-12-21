import { open, seal } from './crypto.js';

const REQUEST_TIMEOUT = 35000;
const PAIR_TIMEOUT = 15000;
const PING_EVERY = 25000;
const PONG_WAIT = 3000;
const SILENCE_LIMIT = 5000;
const CONNECT_LIMIT = 6000;
const TV_SILENCE = 12000;
// The TV answers within 30 s (P5): until then a silent session is kept for a late answer.
const TV_ANSWER_LIMIT = 30000;
// Retries run only while the page is visible, so the pause stays short.
const BACKOFF = [1000, 2000, 4000];
const SOCKET_OPEN = 1;
// These only read, so a new session may send them again. `play` is never sent twice.
const REPEATABLE = new Set(['list', 'search', 'bookmarks', 'item', 'season']);

export class RemoteError extends Error {
  constructor(code) {
    super(code);
    this.code = code;
  }
}

/**
 * Phone side of protocol v1. States: scan (no valid code), connecting, off (the server says the TV is absent),
 * lost (the socket did not open or closed), silent (the socket works, the TV gives no session or answer),
 * denied (the TV removed this phone; a reload starts as scan), ready.
 */
export class Link {
  state = 'connecting';
  #deps;
  #code = null;
  #socket = null;
  #sid = null;
  #sent = 0;
  #received = 0;
  #lastRequest = 0;
  #attempt = 0;
  #stopped = true;
  #pending = new Map();
  #incoming = Promise.resolve();
  #outgoing = Promise.resolve();
  #retryTimer;
  #pingTimer;
  #pongTimer;
  #pairTimer;
  #limitTimer;
  #silenceTimer;

  constructor({ store, name, url, WebSocket, document, onState, onIdentity }) {
    this.#deps = { store, name, url, WebSocket, document, onState, onIdentity };
    document.addEventListener('visibilitychange', () => this.#visibilityChanged());
  }

  start(code) {
    this.#disconnect();
    this.#reject();
    this.#code = code;
    this.#attempt = 0;
    this.#stopped = false;
    if (!this.#credentials()) return this.#halt();
    this.#setState('connecting');
    this.#connect();
  }

  /** The page goes away: a socket kept in the back-forward cache would be dead on return. */
  suspend() {
    if (this.#stopped) return;
    this.#disconnect();
    this.#setState('connecting');
  }

  /** The page is back: connects at once, or checks the socket that is still there. */
  resume() {
    if (this.#stopped) return;
    if (this.#socket) return this.#ping();
    this.#attempt = 0;
    this.#connect();
  }

  request(type, params = {}) {
    if (this.state !== 'ready') return Promise.reject(new RemoteError('offline'));
    const id = ++this.#lastRequest;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => this.#settle(id)?.reject(new RemoteError('timeout')), REQUEST_TIMEOUT);
      const request = { resolve, reject, timer, message: { m: type, r: id, ...params } };
      this.#pending.set(id, request);
      this.#send(request);
    });
  }

  #send(request) {
    clearTimeout(request.check);
    request.check = setTimeout(() => this.#ping(), SILENCE_LIMIT);
    if (this.#silenceTimer === undefined) this.#watch();
    this.#post(request.message);
  }

  /** While a request waits, the TV has 12 s to send its next frame. */
  #watch() {
    clearTimeout(this.#silenceTimer);
    this.#silenceTimer = undefined;
    if (this.#sid && this.#pending.size) this.#silenceTimer = setTimeout(() => this.#tvSilent(), TV_SILENCE);
  }

  /** The session stays for a late answer; after that a new socket asks the server about the TV. */
  #tvSilent() {
    this.#silenceTimer = undefined;
    this.#setState('silent');
    this.#limit(() => this.#lost({ atOnce: true, state: 'silent' }), TV_ANSWER_LIMIT - TV_SILENCE);
  }

  /** Any frame of the TV shows that it lives. */
  #heard() {
    if (!this.#sid) return;
    this.#watch();
    if (this.state !== 'silent') return;
    clearTimeout(this.#limitTimer);
    this.#setState('ready');
  }

  #credentials() {
    return this.#code ?? this.#deps.store.load();
  }

  #setState(state) {
    if (this.state === state) return;
    this.state = state;
    // A screen that throws must not stop the retry timer or the frame that changed the state.
    try {
      this.#deps.onState(state);
    } catch (error) {
      console.error(error);
    }
  }

  /** Waiting requests go out first: onState may add new ones, and those are already sent. */
  #becomeReady() {
    for (const request of this.#pending.values()) this.#send(request);
    this.#setState('ready');
  }

  #connect() {
    clearTimeout(this.#retryTimer);
    const socket = new this.#deps.WebSocket(this.#deps.url(this.#credentials().room));
    this.#socket = socket;
    const queue = (task) => {
      this.#incoming = this.#incoming
        .then(() => (socket === this.#socket ? task() : undefined))
        .catch((error) => console.error(error));
    };
    socket.onopen = () => queue(() => {
      // Open but still without a session: the server's hello is due now.
      if (!this.#sid) this.#limit();
      this.#ping();
    });
    socket.onmessage = (event) => queue(() => this.#receive(socket, event.data));
    socket.onclose = () => queue(() => this.#lost());
    this.#limit();
  }

  /** Time for the next step towards a session: the open socket, then `h` or the news that the TV is absent. */
  #limit(expired = () => this.#lost(), wait = CONNECT_LIMIT) {
    clearTimeout(this.#limitTimer);
    this.#limitTimer = setTimeout(expired, wait);
  }

  #disconnect() {
    clearTimeout(this.#retryTimer);
    clearTimeout(this.#pingTimer);
    clearTimeout(this.#pongTimer);
    clearTimeout(this.#limitTimer);
    this.#pongTimer = undefined;
    const socket = this.#socket;
    this.#socket = null;
    socket?.close();
    this.#endSession();
  }

  #lost({ atOnce = false, state = 'lost' } = {}) {
    this.#disconnect();
    this.#setState(state);
    if (this.#deps.document.hidden) return;
    if (atOnce) return this.#connect();
    const delay = BACKOFF[Math.min(this.#attempt++, BACKOFF.length - 1)];
    this.#retryTimer = setTimeout(() => this.#connect(), delay);
  }

  #halt(state = 'scan') {
    this.#stopped = true;
    this.#disconnect();
    this.#reject();
    this.#setState(state);
  }

  #visibilityChanged() {
    if (!this.#deps.document.hidden) return this.resume();
    clearTimeout(this.#retryTimer);
    clearTimeout(this.#pingTimer);
  }

  #ping() {
    clearTimeout(this.#pingTimer);
    if (this.#socket?.readyState !== SOCKET_OPEN || this.#pongTimer !== undefined) return;
    this.#socket.send('ping');
    this.#pongTimer = setTimeout(() => this.#lost({ atOnce: true }), PONG_WAIT);
  }

  async #receive(socket, data) {
    if (data === 'pong') {
      clearTimeout(this.#pongTimer);
      this.#pongTimer = undefined;
      clearTimeout(this.#pingTimer);
      if (!this.#deps.document.hidden) this.#pingTimer = setTimeout(() => this.#ping(), PING_EVERY);
      return;
    }
    let frame;
    try {
      frame = JSON.parse(data);
    } catch {
      return;
    }
    if (frame.e === 'hello') {
      this.#attempt = 0;
      this.#awaitSession(frame.tv);
    } else if (frame.e === 'tv') {
      // A TV that left fails every request; one that came back gets the repeatable ones again.
      this.#endSession();
      if (!frame.on) this.#reject();
      this.#awaitSession(frame.on);
    } else if (frame.e === 'unknown') {
      if (this.#code) return this.#heard();
      this.#deps.store.clear();
      this.#deps.onIdentity();
      this.#halt('denied');
    } else if (frame.h) {
      this.#beginSession(frame.h);
    } else if (frame.b && this.#sid) {
      this.#heard();
      await this.#unseal(socket, frame.b);
    }
  }

  /** A silent TV stays silent until its session comes. */
  #awaitSession(tvPresent) {
    if (!tvPresent) {
      clearTimeout(this.#limitTimer);
      return this.#setState('off');
    }
    this.#limit(() => this.#lost({ state: 'silent' }));
    if (this.state !== 'silent') this.#setState('connecting');
  }

  #beginSession(sid) {
    clearTimeout(this.#limitTimer);
    this.#endSession();
    this.#sid = sid;
    this.#sent = 0;
    this.#received = 0;
    if (!this.#code) return this.#becomeReady();
    this.#setState('connecting');
    // An identity of this room is this phone's older record: the TV replaces it.
    const held = this.#deps.store.load();
    const was = held?.room === this.#code.room ? { was: held.id } : {};
    this.#post({ m: 'pair', name: this.#deps.name, ...was });
    this.#pairTimer = setTimeout(() => this.#pairingFailed(), PAIR_TIMEOUT);
  }

  #endSession() {
    this.#sid = null;
    clearTimeout(this.#pairTimer);
    this.#reject((request) => !REPEATABLE.has(request.message.m));
    this.#watch();
  }

  #reject(which = () => true) {
    for (const [id, request] of [...this.#pending]) {
      if (which(request)) this.#settle(id).reject(new RemoteError('offline'));
    }
  }

  #pairingFailed() {
    if (!this.#deps.store.load()) return this.#halt();
    this.#deps.onIdentity();
    this.start(null);
  }

  #post(message) {
    const socket = this.#socket;
    const sid = this.#sid;
    const code = this.#code;
    const saved = code ? null : this.#deps.store.load();
    const room = (code ?? saved)?.room;
    if (!room) return;
    const payload = { s: sid, n: ++this.#sent, ...message };
    this.#outgoing = this.#outgoing
      .then(async () => {
        const box = await seal(code ? code.pairKey : saved.key, room, 'p2t', payload);
        if (socket !== this.#socket || sid !== this.#sid || socket.readyState !== SOCKET_OPEN) return;
        socket.send(JSON.stringify({ k: code ? 'p' : saved.id, b: box }));
      })
      .catch((error) => console.error(error));
  }

  async #unseal(socket, box) {
    const credentials = this.#credentials();
    const sid = this.#sid;
    const message = await open(this.#code ? credentials.pairKey : credentials.key, credentials.room, 't2p', box);
    if (socket !== this.#socket || sid !== this.#sid) return;
    if (!message || message.s !== sid || !(message.n > this.#received)) return;
    this.#received = message.n;
    if (message.m === 'paired' && this.#code) {
      clearTimeout(this.#pairTimer);
      this.#deps.store.save({ room: this.#code.room, id: message.id, key: message.key, tv: message.tv });
      this.#code = null;
      this.#deps.onIdentity();
      this.#becomeReady();
    } else if (message.m === 'ok') {
      this.#settle(message.r)?.resolve(message.d);
    } else if (message.m === 'err') {
      this.#settle(message.r)?.reject(new RemoteError(message.code));
    }
  }

  #settle(id) {
    const request = this.#pending.get(id);
    if (request) {
      clearTimeout(request.timer);
      clearTimeout(request.check);
      this.#pending.delete(id);
      if (!this.#pending.size) this.#watch();
    }
    return request;
  }
}
