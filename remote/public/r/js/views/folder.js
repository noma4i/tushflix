import { track } from '../../../analytics.js';
import t from '../config/locales/ru.js';
import { backButton, el } from './dom.js';
import { pagedGrid } from './grid.js';

export function folderView(route, { link, nav }) {
  const root = el('main', 'view');
  const header = el('header', 'bar');
  header.append(backButton(nav), el('h1', 'bar-title', route.title));
  const grid = pagedGrid({
    load: (page) => link.request('list', { src: `folder:${route.id}`, page }),
    onOpen: (item) => {
      track('open_item', { from: 'folder' });
      nav.go({ v: 'item', id: item.id });
    },
    emptyText: t.listEmpty,
  });
  root.append(header, grid.el);
  return { el: root, resume: grid.resume, destroy: grid.destroy };
}
