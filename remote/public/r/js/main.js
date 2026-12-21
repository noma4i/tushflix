import t from './config/locales/ru.js';
import { Link } from './link.js';
import { createNav } from './nav.js';
import { createStore, parseCode } from './store.js';
import { folderView } from './views/folder.js';
import { homeView } from './views/home.js';
import { itemView } from './views/item.js';
import { searchView } from './views/search.js';

const app = document.getElementById('app');
const status = document.getElementById('status');
const statusTitle = document.getElementById('status-title');
const statusHint = document.getElementById('status-hint');
const statusMark = document.getElementById('status-mark');
const statusLoader = document.getElementById('status-loader');
statusLoader.alt = t.loading;
const screens = {
  scan: [t.scanTitle, ''],
  off: [t.offTitle, t.offHint],
  lost: [t.lostTitle, t.lostHint],
  connecting: ['', ''],
};

let nav;
let started = false;

function showState(state) {
  const ready = state === 'ready';
  status.hidden = ready;
  app.inert = !ready;
  if (!ready) {
    [statusTitle.textContent, statusHint.textContent] = screens[state];
    statusMark.hidden = state === 'connecting';
    statusLoader.hidden = state !== 'connecting';
    document.activeElement?.blur();
  } else if (!started) {
    started = true;
    nav.start();
  } else {
    nav.resume();
  }
}

const link = new Link({
  store: createStore(localStorage),
  name: /iPhone|iPad|Android/.exec(navigator.userAgent)?.[0] ?? 'Browser',
  url: (room) => `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/api/ws/${room}?r=phone`,
  WebSocket,
  document,
  onState: showState,
  onCodeUsed: () => history.replaceState(history.state, '', location.pathname),
});
nav = createNav(app, { home: homeView, search: searchView, folder: folderView, item: itemView }, { link });

// A new scan in an open tab changes only the fragment, so the page does not reload.
addEventListener('hashchange', () => {
  const code = parseCode(location.hash);
  if (code) link.start(code);
});

showState(link.state);
link.start(parseCode(location.hash));
