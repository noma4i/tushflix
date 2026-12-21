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
  readyState = 1;
  frames = [];
  waiting = [];

  constructor() {
    MockSocket.all.push(this);
  }

  send(data) {
    if (data === 'ping') return;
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
    onState: () => {
      for (const waiter of waiting.splice(0)) waiter();
    },
    onCodeUsed: () => codesUsed++,
  });
  async function reach(state) {
    while (link.state !== state) await new Promise((resolve) => waiting.push(resolve));
  }
  return { link, store, page, reach, codesUsed: () => codesUsed, socket: () => MockSocket.all.at(-1) };
}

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
  const { link, socket } = await ready(context);

  const refused = link.request('item', { id: 9 });
  const { r } = await open(PHONE_KEY, ROOM, 'p2t', (await socket().next()).b);
  await fromTv(socket(), PHONE_KEY, { s: 'sid1', n: 1, m: 'err', r, code: 'not_found' });
  await assert.rejects(refused, { code: 'not_found' });

  const silent = link.request('item', { id: 9 });
  context.mock.timers.tick(35000);
  await assert.rejects(silent, { code: 'timeout' });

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
