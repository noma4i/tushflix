import { open, seal } from './crypto.js';

const REQUEST_TIMEOUT = 35000;
const PAIR_TIMEOUT = 15000;
const PING_EVERY = 25000;
const PONG_WAIT = 5000;
const BACKOFF = [1000, 2000, 4000, 8000, 16000, 30000];
const SOCKET_OPEN = 1;

export class RemoteError extends Error {
  constructor(code) {
    super(code);
    this.code = code;
  }
}

/**
 * Phone side of protocol v1. States: scan (no valid code), connecting, off (the server says the TV is absent),
 * lost (the socket did not open or closed), ready.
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

  constructor({ store, name, url, WebSocket, document, onState, onCodeUsed }) {
    this.#deps = { store, name, url, WebSocket, document, onState, onCodeUsed };
    document.addEventListener('visibilitychange', () => this.#visibilityChanged());
  }

  start(code) {
    this.#disconnect();
    this.#code = code;
    this.#attempt = 0;
    this.#stopped = false;
    if (!this.#credentials()) return this.#halt();
    this.#setState('connecting');
    this.#connect();
  }

  request(type, params = {}) {
    if (this.state !== 'ready') return Promise.reject(new RemoteError('offline'));
    const id = ++this.#lastRequest;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => this.#settle(id)?.reject(new RemoteError('timeout')), REQUEST_TIMEOUT);
      this.#pending.set(id, { resolve, reject, timer });
      this.#post({ m: type, r: id, ...params });
    });
  }

  #credentials() {
    return this.#code ?? this.#deps.store.load();
  }

  #setState(state) {
    if (this.state === state) return;
    this.state = state;
    this.#deps.onState(state);
  }

  #connect() {
    clearTimeout(this.#retryTimer);
    const socket = new this.#deps.WebSocket(this.#deps.url(this.#credentials().room));
    this.#socket = socket;
    const queue = (task) => {
      this.#incoming = this.#incoming.then(() => (socket === this.#socket ? task() : undefined));
    };
    socket.onopen = () => queue(() => this.#ping());
    socket.onmessage = (event) => queue(() => this.#receive(socket, event.data));
    socket.onclose = () => queue(() => this.#lost());
  }

  #disconnect() {
    clearTimeout(this.#retryTimer);
    clearTimeout(this.#pingTimer);
    clearTimeout(this.#pongTimer);
    this.#pongTimer = undefined;
    const socket = this.#socket;
    this.#socket = null;
    socket?.close();
    this.#endSession();
  }

  #lost() {
    this.#disconnect();
    this.#setState('lost');
    if (this.#deps.document.hidden) return;
    const delay = BACKOFF[Math.min(this.#attempt++, BACKOFF.length - 1)];
    this.#retryTimer = setTimeout(() => this.#connect(), delay);
  }

  #halt() {
    this.#stopped = true;
    this.#disconnect();
    this.#setState('scan');
  }

  #visibilityChanged() {
    if (this.#stopped) return;
    if (this.#deps.document.hidden) {
      clearTimeout(this.#retryTimer);
      clearTimeout(this.#pingTimer);
    } else if (!this.#socket) {
      this.#attempt = 0;
      this.#connect();
    } else {
      this.#ping();
    }
  }

  #ping() {
    clearTimeout(this.#pingTimer);
    if (this.#socket?.readyState !== SOCKET_OPEN || this.#pongTimer !== undefined) return;
    this.#socket.send('ping');
    this.#pongTimer = setTimeout(() => this.#lost(), PONG_WAIT);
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
      this.#setState(frame.tv ? 'connecting' : 'off');
    } else if (frame.e === 'tv') {
      this.#endSession();
      this.#setState(frame.on ? 'connecting' : 'off');
    } else if (frame.e === 'unknown') {
      if (this.#code) return;
      this.#deps.store.clear();
      this.#halt();
    } else if (frame.h) {
      this.#beginSession(frame.h);
    } else if (frame.b && this.#sid) {
      await this.#unseal(socket, frame.b);
    }
  }

  #beginSession(sid) {
    this.#endSession();
    this.#sid = sid;
    this.#sent = 0;
    this.#received = 0;
    if (!this.#code) return this.#setState('ready');
    this.#setState('connecting');
    this.#post({ m: 'pair', name: this.#deps.name });
    this.#pairTimer = setTimeout(() => this.#pairingFailed(), PAIR_TIMEOUT);
  }

  #endSession() {
    this.#sid = null;
    clearTimeout(this.#pairTimer);
    for (const id of [...this.#pending.keys()]) this.#settle(id).reject(new RemoteError('offline'));
  }

  #pairingFailed() {
    if (!this.#deps.store.load()) return this.#halt();
    this.#deps.onCodeUsed();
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
    this.#outgoing = this.#outgoing.then(async () => {
      const box = await seal(code ? code.pairKey : saved.key, room, 'p2t', payload);
      if (socket !== this.#socket || sid !== this.#sid || socket.readyState !== SOCKET_OPEN) return;
      socket.send(JSON.stringify({ k: code ? 'p' : saved.id, b: box }));
    });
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
      this.#deps.onCodeUsed();
      this.#setState('ready');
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
      this.#pending.delete(id);
    }
    return request;
  }
}
