import { track } from '../../../analytics.js';
import t from '../config/locales/ru.js';
import { button, el, emptyState, icon, loadInto } from './dom.js';
import { pagedGrid } from './grid.js';

function folders(link, nav) {
  const box = el('div');
  const load = loadInto(box, () => link.request('bookmarks'), (data) => {
    if (!data.folders.length) return box.append(emptyState(t.bookmarksEmpty));
    const list = el('ul', 'rows');
    for (const folder of data.folders) {
      const row = button('row', undefined, () => {
        track('open_folder');
        nav.go({ v: 'folder', id: folder.id, title: folder.t });
      });
      row.append(el('span', 'row-title', folder.t), el('span', 'row-meta', t.folderCount(folder.n)));
      const entry = el('li');
      entry.append(row);
      list.append(entry);
    }
    box.append(list);
  });
  return { el: box, resume: load.resume };
}

export function homeView(route, { link, nav }) {
  const root = el('main', 'view');
  const header = el('header', 'bar');
  const brand = icon('wordmark', 'brand');
  brand.alt = 'Tushflix';
  const search = button('icon-button', undefined, () => nav.go({ v: 'search' }));
  search.ariaLabel = t.search;
  search.append(icon('search'));
  header.append(brand, search);

  const tabs = el('nav', 'tabs');
  const content = el('div');
  const buttons = new Map();
  let current;

  function select(tab) {
    for (const [key, node] of buttons) node.ariaPressed = String(key === tab);
    nav.remember({ tab });
    current?.destroy?.();
    current = tab === 'bookmarks'
      ? folders(link, nav)
      : pagedGrid({
        load: (page) => link.request('list', { src: tab, page }),
        onOpen: (item) => {
          track('open_item', { from: 'home' });
          nav.go({ v: 'item', id: item.id });
        },
        emptyText: t.listEmpty,
      });
    content.replaceChildren(current.el);
    scrollTo(0, 0);
  }

  for (const [key, label] of Object.entries(t.tabs)) {
    const node = button('chip', label, () => {
      track('select_tab', { tab: key });
      select(key);
    });
    buttons.set(key, node);
    tabs.append(node);
  }
  root.append(header, tabs, content);
  select(t.tabs[route.tab] ? route.tab : 'popular');
  return { el: root, resume: () => current.resume() };
}
