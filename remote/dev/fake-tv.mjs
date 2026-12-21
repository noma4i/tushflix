// TV side of protocol v1 with sample data: node remote/dev/fake-tv.mjs [host:port] [mode]  (default localhost:8787)
// Modes show the states of the page: empty = nothing in any list, fail = every request fails,
// fail-more = lists fail after their first page, unknown = the paired phone is told it was removed.
import { open, seal, toBase64Url } from '../public/r/js/crypto.js';

const host = process.argv[2] ?? 'localhost:8787';
const mode = process.argv[3];
const random = (bytes) => toBase64Url(crypto.getRandomValues(new Uint8Array(bytes)));
const room = random(16);
const token = random(32);
const pairKey = random(16);
const phones = new Map();
const sessions = new Map();
const PAGE = 24;

const catalog = Array.from({ length: 60 }, (_, index) => {
  const serial = index % 3 === 0;
  return {
    id: index + 1,
    t: `Sample title ${index + 1}`,
    o: `Original ${index + 1}`,
    y: 1990 + (index % 35),
    serial,
    ...(serial && { sub: 's02e03' }),
  };
});
const folders = [{ id: 1, t: 'Favourites', n: 7 }, { id: 2, t: 'Later', n: 0 }];
const episodeCount = (season) => (season === 1 ? 8 : 10);

function page(items, number) {
  const start = (number - 1) * PAGE;
  return { items: items.slice(start, start + PAGE), more: start + PAGE < items.length };
}

const answers = {
  list: ({ src, page: number }) => page(src === 'folder:2' ? [] : catalog.slice(0, src === 'folder:1' ? 7 : 60), number),
  search: ({ q, page: number }) => page(catalog.filter((item) => item.t.toLowerCase().includes(q.toLowerCase())), number),
  bookmarks: () => ({ folders }),
  item: ({ id }) => {
    const item = catalog[id - 1];
    return item && {
      ...item,
      kp: '7.8',
      imdb: '7.4',
      plot: 'A long plot of the sample title. '.repeat(8),
      ...(item.serial && {
        seasons: [2, 1].map((n) => ({ n, count: episodeCount(n) })),
        resume: { season: 1, n: 3, v: id * 1000 + 102 },
      }),
    };
  },
  season: ({ id, season }) => ({
    eps: Array.from({ length: episodeCount(season) }, (_, index) => ({
      v: id * 1000 + season * 100 + index,
      n: index + 1,
      t: `Episode ${index + 1}`,
      watched: season === 1 && index < 2,
    })),
  }),
  play: ({ id, v }) => {
    process.stdout.write(`play id=${id} v=${v ?? 'default'}\n`);
    return {};
  },
};

const nothing = () => ({ items: [], more: false });
const emptyAnswers = { list: nothing(), search: nothing(), bookmarks: { folders: [] } };

const socket = new WebSocket(`ws://${host}/api/ws/${room}?r=tv`, { headers: { Authorization: `Bearer ${token}` } });
let queue = Promise.resolve();

async function reply(cid, message) {
  const session = sessions.get(cid);
  const box = await seal(session.key, room, 't2p', { s: session.sid, n: ++session.sent, ...message });
  socket.send(JSON.stringify({ c: cid, b: box }));
}

async function receive({ e, c, k, b }) {
  if (e === 'open') {
    const sid = random(16);
    sessions.set(c, { sid, sent: 0, received: 0 });
    socket.send(JSON.stringify({ c, h: sid }));
    return;
  }
  if (e === 'close') {
    sessions.delete(c);
    return;
  }
  const session = sessions.get(c);
  if (!session) return;
  const key = k === 'p' ? pairKey : mode !== 'unknown' && phones.get(k);
  if (!key) {
    socket.send(JSON.stringify({ c, e: 'unknown' }));
    return;
  }
  const message = await open(key, room, 'p2t', b);
  if (!message || message.s !== session.sid || !(message.n > session.received)) return;
  session.received = message.n;
  session.key = key;
  if (message.m === 'pair' && k === 'p') {
    const id = random(8);
    const phoneKey = random(16);
    phones.set(id, phoneKey);
    await reply(c, { m: 'paired', id, key: phoneKey, tv: 'Fake TV' });
    session.key = phoneKey;
    process.stdout.write(`paired ${message.name}\n`);
    return;
  }
  const failed = mode === 'fail' || (mode === 'fail-more' && message.page > 1);
  const data = failed ? undefined : (mode === 'empty' && emptyAnswers[message.m]) || answers[message.m]?.(message);
  await reply(c, data ? { m: 'ok', r: message.r, d: data } : { m: 'err', r: message.r, code: failed ? 'failed' : 'not_found' });
}

socket.onopen = () => process.stdout.write(`http://${host}/r/#${room}.${pairKey}\n`);
socket.onmessage = (event) => {
  if (event.data === 'pong') return;
  queue = queue.then(() => receive(JSON.parse(event.data)));
};
socket.onclose = (event) => {
  process.stdout.write(`closed ${event.code}\n`);
  process.exit(1);
};
setInterval(() => {
  if (socket.readyState === WebSocket.OPEN) socket.send('ping');
}, 25000);
