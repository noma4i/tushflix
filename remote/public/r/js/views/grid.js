import t from '../config/locales/ru.js';
import { button, el, emptyState, failure, image } from './dom.js';

function card(item, onOpen) {
  const node = button('card', undefined, () => onOpen(item));
  node.append(image(item.p, 'poster'), el('span', 'card-title', item.t), el('span', 'card-meta', item.sub ?? item.y ?? ''));
  const entry = el('li');
  entry.append(node);
  return entry;
}

/** Poster grid that asks for the next page while its end is near the screen. */
export function pagedGrid({ load, onOpen, emptyText }) {
  const root = el('div');
  const list = el('ul', 'grid');
  const tail = el('div', 'tail');
  root.append(list, tail);
  const seen = new Set();
  let page = 1;
  let busy = false;
  let done = false;
  let failed = false;

  const watcher = new IntersectionObserver((entries) => {
    if (entries.some((entry) => entry.isIntersecting)) next();
  }, { rootMargin: '600px' });

  async function next() {
    if (busy || done || failed) return;
    busy = true;
    tail.replaceChildren(el('p', 'note', t.loading));
    try {
      const data = await load(page);
      for (const item of data.items) {
        if (seen.has(item.id)) continue;
        seen.add(item.id);
        list.append(card(item, onOpen));
      }
      page += 1;
      done = !data.more;
      tail.replaceChildren();
      if (done && !seen.size) tail.append(emptyState(emptyText));
    } catch {
      failed = true;
      tail.replaceChildren(failure(resume, { picture: !seen.size }));
    }
    busy = false;
    if (!done && !failed) {
      // Observing anew reports a tail that is still on screen after a short page.
      watcher.unobserve(tail);
      watcher.observe(tail);
    }
  }

  function resume() {
    if (!failed) return;
    failed = false;
    next();
  }

  watcher.observe(tail);
  return { el: root, resume, destroy: () => watcher.disconnect() };
}
