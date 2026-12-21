import assert from 'node:assert/strict';
import { test } from 'node:test';

import { open, seal, toBase64Url } from '../public/r/js/crypto.js';
import { Link } from '../public/r/js/link.js';
import { createStore, parseCode } from '../public/r/js/store.js';

const ROOM = 'AAECAwQFBgcICQoLDA0ODw';
const KEY = toBase64Url(Uint8Array.from({ length: 16 }, (_, i) => i));
const PHONE_KEY = toBase64Url(new Uint8Array(16).fill(7));
const PAIRING = { room: ROOM, id: 'phone1', key: PHONE_KEY, tv: 'TV' };

class MockSocket {
  static all = [];
  static initialState = 1;
  readyState = MockSocket.initialState;
  pings = 0;
  frames = [];
  waiting = [];

  constructor() {
    MockSocket.all.push(this);
  }

  send(data) {
    if (data === 'ping') {
      this.pings += 1;
      return;
    }
    const frame = JSON.parse(data);
    const waiter = this.waiting.shift();
    if (waiter) waiter(frame);
    else this.frames.push(frame);
  }

  close() {
    this.readyState = 3;
  }

  next() {
    return this.frames.length ? Promise.resolve(this.frames.shift()) : new Promise((resolve) => this.waiting.push(resolve));
  }

  deliver(frame) {
    this.onmessage({ data: JSON.stringify(frame) });
  }
}

function setup(saved) {
  MockSocket.all = [];
  MockSocket.initialState = 1;
  const hooks = {};
  const values = new Map();
  const store = createStore({
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: (key) => values.delete(key),
  });
  if (saved) store.save(saved);
  const waiting = [];
  const page = { hidden: false, listeners: [], addEventListener: (_, listener) => page.listeners.push(listener) };
  let codesUsed = 0;
  const link = new Link({
    store,
    name: 'iPhone',
    url: (room) => `ws://test/${room}`,
    WebSocket: MockSocket,
    document: page,
    onState: (state) => {
      for (const waiter of waiting.splice(0)) waiter();
      hooks.onState?.(state);
    },
    onCodeUsed: () => codesUsed++,
  });
  async function reach(state) {
    while (link.state !== state) await new Promise((resolve) => waiting.push(resolve));
  }
  return { link, store, page, reach, hooks, codesUsed: () => codesUsed, socket: () => MockSocket.all.at(-1) };
}

/** Lets the queued frames run; setImmediate is not mocked. */
const flush = () => new Promise((resolve) => setImmediate(resolve));

const sentBy = async (socket) => open(PHONE_KEY, ROOM, 'p2t', (await socket.next()).b);

function greet(socket, sid) {
  socket.deliver({ e: 'hello', c: 1, tv: true });
  socket.deliver({ h: sid });
}

const fromTv = async (socket, key, message) => socket.deliver({ b: await seal(key, ROOM, 't2p', message) });

async function ready(context) {
  context.mock.timers.enable({ apis: ['setTimeout'] });
  const phone = setup(PAIRING);
  phone.link.start(null);
  greet(phone.socket(), 'sid1');
  await phone.reach('ready');
  return phone;
}

test('box of the P5 test vector', async () => {
  const iv = Uint8Array.from({ length: 12 }, (_, i) => i);
  const box = await seal(KEY, ROOM, 'p2t', { s: 'x', n: 1, m: 'pair' }, iv);

  assert.equal(box, 'AAECAwQFBgcICQoL6E7U7Fw5j3Zn8A-oDJJcKt4EIMQjjJSExFzS0eEmPYecBDCVKMFFUjH3');
  assert.deepEqual(await open(KEY, ROOM, 'p2t', box), { s: 'x', n: 1, m: 'pair' });
  assert.equal(await open(KEY, ROOM, 't2p', box), null);
});

test('only a fragment with a room and a pair key is a code', () => {
  assert.deepEqual(parseCode(`#${ROOM}.${KEY}`), { room: ROOM, pairKey: KEY });
  assert.equal(parseCode(''), null);
  assert.equal(parseCode(`#${ROOM}`), null);
});

test('no code and no stored phone shows the scan page without a socket', () => {
  const { link } = setup();
  link.start(null);

  assert.equal(link.state, 'scan');
  assert.equal(MockSocket.all.length, 0);
});

test('pairing stores the phone key, drops the code and continues the session with it', async () => {
  const { link, store, reach, socket, codesUsed } = setup();
  link.start({ room: ROOM, pairKey: KEY });
  greet(socket(), 'sid1');

  const pair = await socket().next();
  assert.equal(pair.k, 'p');
  assert.deepEqual(await open(KEY, ROOM, 'p2t', pair.b), { s: 'sid1', n: 1, m: 'pair', name: 'iPhone' });
  await fromTv(socket(), KEY, { s: 'sid1', n: 1, m: 'paired', id: 'phone1', key: PHONE_KEY, tv: 'TV' });
  await reach('ready');
  assert.deepEqual(store.load(), PAIRING);
  assert.equal(codesUsed(), 1);

  const answer = link.request('list', { src: 'hot', page: 1 });
  const sent = await socket().next();
  assert.equal(sent.k, 'phone1');
  const message = await open(PHONE_KEY, ROOM, 'p2t', sent.b);
  assert.deepEqual(message, { s: 'sid1', n: 2, m: 'list', r: message.r, src: 'hot', page: 1 });
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 2, m: 'ok', r: message.r, d: { items: [], more: false } });
  assert.deepEqual(await answer, { items: [], more: false });
});

test('frames with a wrong direction, session, key or an old number are dropped', async (context) => {
  const { link, socket } = await ready(context);
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 5, m: 'ok', r: 0, d: {} });

  const answer = link.request('bookmarks');
  const { r } = await open(PHONE_KEY, ROOM, 'p2t', (await socket().next()).b);
  const forged = (n, s) => ({ s, n, m: 'ok', r, d: 'forged' });
  socket().deliver({ b: await seal(PHONE_KEY, ROOM, 'p2t', forged(6, 'sid1')) });
  await fromTv(socket(), PHONE_KEY, forged(7, 'other'));
  await fromTv(socket(), PHONE_KEY, forged(5, 'sid1'));
  await fromTv(socket(), KEY, forged(8, 'sid1'));
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 6, m: 'ok', r, d: 'real' });

  assert.equal(await answer, 'real');
});

test('a request fails on a TV error, after 35 s of silence and when the TV leaves', async (context) => {
  const { link, reach, socket } = await ready(context);

  const refused = link.request('item', { id: 9 });
  const { r } = await open(PHONE_KEY, ROOM, 'p2t', (await socket().next()).b);
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 1, m: 'err', r, code: 'not_found' });
  await assert.rejects(refused, { code: 'not_found' });

  const silent = link.request('item', { id: 9 });
  context.mock.timers.tick(5000);
  socket().onmessage({ data: 'pong' });
  await flush();
  context.mock.timers.tick(30000);
  await assert.rejects(silent, { code: 'timeout' });

  greet(socket(), 'sid2');
  await reach('ready');
  const interrupted = link.request('item', { id: 9 });
  socket().deliver({ e: 'tv', on: false });
  await assert.rejects(interrupted, { code: 'offline' });
  assert.equal(link.state, 'off');
});

test('a lost socket reconnects with backoff and on return to the page, with the phone key', async (context) => {
  const { link, page, reach, socket } = await ready(context);

  socket().onclose();
  await reach('lost');
  context.mock.timers.tick(1000);
  assert.equal(MockSocket.all.length, 2);

  greet(socket(), 'sid2');
  await reach('ready');
  link.request('bookmarks').catch(() => {});
  const sent = await socket().next();
  assert.equal(sent.k, 'phone1');
  const message = await open(PHONE_KEY, ROOM, 'p2t', sent.b);
  assert.deepEqual([message.s, message.n], ['sid2', 1]);

  page.hidden = true;
  socket().onclose();
  await reach('lost');
  context.mock.timers.tick(60000);
  assert.equal(MockSocket.all.length, 2);
  page.hidden = false;
  page.listeners.forEach((listener) => listener());
  assert.equal(MockSocket.all.length, 3);
});

test('a socket that never opens means no connection, only the server says the TV is off', async (context) => {
  context.mock.timers.enable({ apis: ['setTimeout'] });
  const { link, reach, socket } = setup(PAIRING);
  link.start(null);

  socket().onclose();
  await reach('lost');
  context.mock.timers.tick(1000);
  assert.equal(MockSocket.all.length, 2);

  socket().deliver({ e: 'hello', c: 1, tv: false });
  await reach('off');
});

test('a phone the TV does not know is forgotten and sees the scan page', async (context) => {
  const { store, reach, socket } = await ready(context);

  socket().deliver({ e: 'unknown' });
  await reach('scan');
  context.mock.timers.tick(60000);

  assert.equal(store.load(), null);
  assert.equal(MockSocket.all.length, 1);
});

test('an old QR code leaves a stored phone paired', async (context) => {
  context.mock.timers.enable({ apis: ['setTimeout'] });
  const { link, store, reach, socket, codesUsed } = setup(PAIRING);
  link.start({ room: ROOM, pairKey: KEY });
  greet(socket(), 'sid1');
  await socket().next();

  context.mock.timers.tick(15000);
  greet(socket(), 'sid2');
  await reach('ready');

  assert.equal(MockSocket.all.length, 2);
  assert.equal(codesUsed(), 1);
  assert.deepEqual(store.load(), PAIRING);
});

test('a socket that does not open is dropped at 6 s, the pause stops at 4 s and late events are ignored', async (context) => {
  context.mock.timers.enable({ apis: ['setTimeout'] });
  const { link, reach, socket } = setup(PAIRING);
  MockSocket.initialState = 0;
  link.start(null);
  const first = socket();

  context.mock.timers.tick(5999);
  assert.equal(link.state, 'connecting');
  context.mock.timers.tick(1);
  assert.deepEqual([link.state, first.readyState], ['lost', 3]);

  for (const [index, pause] of [1000, 2000, 4000, 4000].entries()) {
    if (index) context.mock.timers.tick(6000);
    context.mock.timers.tick(pause - 1);
    assert.equal(MockSocket.all.length, index + 1);
    context.mock.timers.tick(1);
    assert.equal(MockSocket.all.length, index + 2);
  }

  greet(first, 'old');
  first.onclose();
  await flush();
  assert.deepEqual([link.state, MockSocket.all.length], ['lost', 5]);

  socket().readyState = 1;
  greet(socket(), 'sid1');
  await reach('ready');
});

test('a TV announced without a session is silent at 6 s, and stays so over the next attempts', async (context) => {
  context.mock.timers.enable({ apis: ['setTimeout'] });
  const { link, reach, socket } = setup(PAIRING);
  link.start(null);
  socket().deliver({ e: 'hello', c: 1, tv: true });
  await flush();

  context.mock.timers.tick(5999);
  assert.equal(link.state, 'connecting');
  context.mock.timers.tick(1);
  assert.equal(link.state, 'silent');

  context.mock.timers.tick(1000);
  assert.equal(MockSocket.all.length, 2);
  socket().deliver({ e: 'hello', c: 2, tv: true });
  await flush();
  assert.equal(link.state, 'silent');
  socket().deliver({ h: 'sid1' });
  await reach('ready');
});

test('12 s without a TV frame shows a silent TV, and a returned TV gets the list request again', async (context) => {
  const { link, reach, socket } = await ready(context);
  const list = link.request('list', { src: 'hot', page: 1 });
  const { r } = await sentBy(socket());
  context.mock.timers.tick(5000);
  socket().onmessage({ data: 'pong' });
  await flush();

  context.mock.timers.tick(6999);
  assert.equal(link.state, 'ready');
  context.mock.timers.tick(1);
  assert.equal(link.state, 'silent');

  socket().deliver({ e: 'tv', on: true });
  socket().deliver({ h: 'sid2' });
  await reach('ready');
  assert.deepEqual(await sentBy(socket()), { s: 'sid2', n: 1, m: 'list', r, src: 'hot', page: 1 });
  await fromTv(socket(), PHONE_KEY, { s: 'sid2', n: 1, m: 'ok', r, d: 'back' });
  assert.equal(await list, 'back');
  assert.equal(MockSocket.all.length, 1);
});

test('every TV frame restarts the 12 s, and an answer in time changes no state', async (context) => {
  const { link, hooks, socket } = await ready(context);
  const states = [];
  hooks.onState = (state) => states.push(state);
  const first = link.request('item', { id: 9 });
  const { r } = await sentBy(socket());
  const second = link.request('item', { id: 10 });
  const next = await sentBy(socket());

  context.mock.timers.tick(5000);
  socket().onmessage({ data: 'pong' });
  await flush();
  context.mock.timers.tick(4000);
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 1, m: 'ok', r, d: 'one' });
  assert.equal(await first, 'one');
  context.mock.timers.tick(11000);
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 2, m: 'ok', r: next.r, d: 'two' });
  assert.equal(await second, 'two');
  context.mock.timers.tick(9000);

  assert.deepEqual(states, []);
});

test('a late answer ends the silent state, a TV silent for 30 s gets a new socket', async (context) => {
  const { link, reach, socket } = await ready(context);
  const slow = link.request('item', { id: 9 });
  const { r } = await sentBy(socket());
  context.mock.timers.tick(5000);
  socket().onmessage({ data: 'pong' });
  await flush();
  context.mock.timers.tick(7000);
  assert.equal(link.state, 'silent');
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 1, m: 'ok', r, d: 'late' });
  assert.equal(await slow, 'late');
  assert.equal(link.state, 'ready');

  link.request('bookmarks').catch(() => {});
  await sentBy(socket());
  context.mock.timers.tick(5000);
  socket().onmessage({ data: 'pong' });
  await flush();
  context.mock.timers.tick(7000);
  assert.equal(link.state, 'silent');
  context.mock.timers.tick(17999);
  assert.equal(MockSocket.all.length, 1);
  context.mock.timers.tick(1);
  assert.deepEqual([link.state, MockSocket.all.length], ['silent', 2]);
  socket().deliver({ e: 'hello', c: 2, tv: false });
  await reach('off');
});

test('a silent request on a dead socket pings, reconnects and is sent again, play is not', async (context) => {
  const { link, reach, socket } = await ready(context);
  const first = socket();
  const list = link.request('list', { src: 'hot', page: 1 });
  const { r } = await sentBy(first);
  const play = link.request('play', { id: 9 });
  await sentBy(first);
  const refused = assert.rejects(play, { code: 'offline' });

  context.mock.timers.tick(5000);
  assert.equal(first.pings, 1);
  context.mock.timers.tick(3000);
  assert.equal(MockSocket.all.length, 2);
  await refused;

  greet(socket(), 'sid2');
  await reach('ready');
  assert.deepEqual(await sentBy(socket()), { s: 'sid2', n: 1, m: 'list', r, src: 'hot', page: 1 });
  await fromTv(socket(), PHONE_KEY, { s: 'sid2', n: 1, m: 'ok', r, d: 'late' });
  assert.equal(await list, 'late');
  assert.equal(socket().frames.length, 0);
});

test('a pong keeps the socket and the request waits on', async (context) => {
  const { link, socket } = await ready(context);
  const answer = link.request('item', { id: 9 });
  const { r } = await sentBy(socket());

  context.mock.timers.tick(5000);
  socket().onmessage({ data: 'pong' });
  await flush();
  context.mock.timers.tick(15000);
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 1, m: 'ok', r, d: 'slow' });

  assert.equal(await answer, 'slow');
  assert.equal(MockSocket.all.length, 1);
});

test('a screen that throws stops neither the retry nor the next frames', async (context) => {
  const reported = context.mock.method(console, 'error', () => {});
  const { link, reach, hooks, socket } = await ready(context);
  hooks.onState = () => {
    throw new Error('screen');
  };

  socket().onclose();
  await reach('lost');
  context.mock.timers.tick(1000);
  greet(socket(), 'sid2');
  await reach('ready');
  const answer = link.request('bookmarks');
  const { r } = await sentBy(socket());
  await fromTv(socket(), PHONE_KEY, { s: 'sid2', n: 1, m: 'ok', r, d: 'alive' });

  assert.equal(await answer, 'alive');
  // lost, connecting after hello, ready
  assert.equal(reported.mock.callCount(), 3);
});

test('a request that cannot be encrypted does not stop the next one', async (context) => {
  const reported = context.mock.method(console, 'error', () => {});
  const { link, store, socket } = await ready(context);
  store.save({ ...PAIRING, key: '!' });
  link.request('bookmarks').catch(() => {});
  store.save(PAIRING);

  const answer = link.request('bookmarks');
  const { r } = await sentBy(socket());
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 1, m: 'ok', r, d: 'next' });

  assert.equal(await answer, 'next');
  assert.equal(reported.mock.callCount(), 1);
});

test('a hidden page closes the socket and a shown one connects again', async (context) => {
  const { link, socket } = await ready(context);

  link.suspend();
  assert.equal(socket().readyState, 3);
  context.mock.timers.tick(60000);
  assert.equal(MockSocket.all.length, 1);
  link.resume();

  assert.equal(MockSocket.all.length, 2);
});
