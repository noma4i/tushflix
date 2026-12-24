import { track } from '../../../analytics.js';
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

  /** Only the first page counts as the search; the grid asks for it again after a failure. */
  async function request(query, page) {
    try {
      const data = await link.request('search', { q: query, page });
      if (page === 1) track('search', { result: data.items.length ? 'found' : 'empty' });
      return data;
    } catch (error) {
      if (page === 1) track('search', { result: 'failed' });
      throw error;
    }
  }

  function run() {
    const query = input.value.trim();
    if (query === shown) return;
    shown = query;
    nav.remember({ q: query }, 'search');
    grid?.destroy();
    grid = query
      ? pagedGrid({
        load: (page) => request(query, page),
        onOpen: (item) => {
          track('open_item', { from: 'search' });
          nav.go({ v: 'item', id: item.id });
        },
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
