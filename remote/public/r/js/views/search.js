import t from '../config/locales/ru.js';
import { backButton, el } from './dom.js';
import { pagedGrid } from './grid.js';

const DEBOUNCE = 300;

export function searchView(route, { link, nav }) {
  const root = el('main', 'view');
  const header = el('header', 'bar');
  const input = el('input', 'search');
  input.type = 'search';
  input.placeholder = t.searchHint;
  input.ariaLabel = t.search;
  input.enterKeyHint = 'search';
  input.autocomplete = 'off';
  input.value = route.q ?? '';
  header.append(backButton(nav), input);
  const results = el('div');
  root.append(header, results);

  let grid;
  let shown = '';
  let timer;

  function run() {
    const query = input.value.trim();
    if (query === shown) return;
    shown = query;
    nav.remember({ q: query }, 'search');
    grid?.destroy();
    grid = query
      ? pagedGrid({
        load: (page) => link.request('search', { q: query, page }),
        onOpen: (item) => nav.go({ v: 'item', id: item.id }),
        emptyText: t.searchEmpty,
      })
      : undefined;
    results.replaceChildren(...(grid ? [grid.el] : []));
  }

  input.addEventListener('input', () => {
    clearTimeout(timer);
    timer = setTimeout(run, DEBOUNCE);
  });
  input.addEventListener('keydown', (event) => {
    if (event.key === 'Enter') input.blur();
  });
  run();

  return {
    el: root,
    resume() {
      if (!input.value) input.focus();
      grid?.resume();
    },
    destroy() {
      clearTimeout(timer);
      grid?.destroy();
    },
  };
}
