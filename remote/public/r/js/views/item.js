import { track } from '../../../analytics.js';
import t from '../config/locales/ru.js';
import { backButton, button, el, image, loadInto, toast } from './dom.js';

async function play(link, control, kind, params) {
  control.disabled = true;
  try {
    await link.request('play', params);
    track('play', { kind, result: 'ok' });
    toast(t.playing);
  } catch {
    track('play', { kind, result: 'failed' });
    toast(t.playFailed);
  }
  control.disabled = false;
}

function episodeRow(link, id, episode) {
  const row = button('row', undefined, (control) => play(link, control, 'episode', { id, v: episode.v }));
  const title = el('span', 'row-title', episode.t ? `${episode.n}. ${episode.t}` : t.episode(episode.n));
  row.append(title, el('span', 'row-meta', episode.watched ? t.watched : ''));
  const entry = el('li');
  entry.append(row);
  return entry;
}

function seasonList(link, item) {
  const root = el('section');
  const chips = el('nav', 'tabs');
  const episodes = el('div');
  root.append(chips, episodes);
  const buttons = new Map();
  let current;

  function select(season) {
    for (const [key, node] of buttons) node.ariaPressed = String(key === season);
    const box = el('div');
    episodes.replaceChildren(box);
    current = loadInto(box, () => link.request('season', { id: item.id, season }), (data) => {
      const list = el('ul', 'rows');
      list.append(...data.eps.map((episode) => episodeRow(link, item.id, episode)));
      box.append(list);
    });
  }

  for (const season of item.seasons ?? []) {
    const node = button('chip', t.season(season.n), () => select(season.n));
    buttons.set(season.n, node);
    chips.append(node);
  }
  const resumed = item.resume?.season;
  const first = buttons.has(resumed) ? resumed : item.seasons?.[0]?.n;
  if (first !== undefined) select(first);
  return { el: root, resume: () => current?.resume() };
}

export function itemView(route, { link, nav }) {
  const root = el('main', 'view');
  const header = el('header', 'bar');
  header.append(backButton(nav));
  const body = el('div');
  root.append(header, body);
  let seasons;

  const load = loadInto(body, () => link.request('item', { id: route.id }), (item) => {
    const hero = el('div', 'hero');
    const info = el('div', 'hero-info');
    info.append(el('h1', 'title', item.t));
    if (item.o) info.append(el('p', 'original', item.o));
    const facts = [item.y, item.kp && t.kp(item.kp), item.imdb && t.imdb(item.imdb)];
    const meta = el('p', 'facts');
    meta.append(...facts.filter(Boolean).map((fact) => el('span', 'fact', fact)));
    const label = item.resume ? t.resume : t.play;
    // The main button of a serial that was not started plays an episode, not a movie.
    const kind = item.resume ? 'resume' : item.serial ? 'episode' : 'movie';
    info.append(meta, button('button play', label, (control) => play(link, control, kind, { id: item.id })));
    hero.append(image(item.p, 'hero-poster'), info);
    body.append(hero);
    if (item.plot) body.append(el('p', 'plot', item.plot));
    if (item.serial) {
      seasons = seasonList(link, item);
      body.append(seasons.el);
    }
  });

  return {
    el: root,
    resume() {
      load.resume();
      seasons?.resume();
    },
  };
}
