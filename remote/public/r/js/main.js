import { track } from '../../analytics.js';
import t from './config/locales/ru.js';
import { Link } from './link.js';
import { createNav } from './nav.js';
import { createStore, deviceName, identityHash, parseCode, parseIdentity, startRule } from './store.js';
import { failure } from './views/dom.js';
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
const tvWithCode = 'icons/qr-tv.svg';
// Title, hint, picture. The title says what the picture shows, so the picture has no text of its own.
const screens = {
  scan: [t.scanTitle, '', tvWithCode],
  off: [t.offTitle, t.offHint, tvWithCode],
  lost: [t.lostTitle, t.lostHint, 'icons/offline.svg'],
  silent: [t.silentTitle, t.silentHint, 'icons/503.svg'],
  denied: [t.deniedTitle, t.deniedHint, 'icons/403.svg'],
  connecting: ['', '', tvWithCode],
};

let nav;
let started = false;

function showState(state) {
  const ready = state === 'ready';
  status.hidden = ready;
  app.inert = !ready;
  if (!ready) {
    [statusTitle.textContent, statusHint.textContent, statusMark.src] = screens[state];
    statusMark.hidden = state === 'connecting';
    statusLoader.hidden = state !== 'connecting';
    document.activeElement?.blur();
  } else if (!started) {
    started = true;
    nav.start();
    track('connect');
  } else {
    nav.resume();
  }
}

/** A view that throws is reported and replaced by the failure block; its button builds the view again. */
function guarded(factory) {
  return (route, context) => {
    const box = document.createElement('div');
    let view;

    function attempt(action) {
      try {
        action();
      } catch (error) {
        console.error(error);
        const broken = view;
        view = undefined;
        box.replaceChildren(failure(() => {
          build();
          resume();
        }));
        broken?.destroy?.();
      }
    }

    function build() {
      attempt(() => {
        view = factory(route, context);
        box.replaceChildren(view.el);
      });
    }

    function resume() {
      attempt(() => view?.resume?.());
    }

    build();
    return { el: box, resume, destroy: () => view?.destroy?.() };
  };
}

/** A browser that blocks the storage of the site throws on the first touch of it. */
function siteStorage() {
  try {
    return localStorage;
  } catch {
    return null;
  }
}

const store = createStore(siteStorage());

/** The address carries the identity of this phone, so a bookmark or a home screen icon connects by itself. */
function writeAddress() {
  const identity = store.load();
  history.replaceState(history.state, '', location.pathname + (identity ? identityHash(identity) : ''));
}

function follow({ code, identity }) {
  if (identity) {
    store.save(identity);
    writeAddress();
  }
  link.start(code ?? null);
}

const link = new Link({
  store,
  name: deviceName(navigator.userAgent),
  url: (room) => `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/api/ws/${room}?r=phone`,
  WebSocket,
  document,
  onState: showState,
  onIdentity: writeAddress,
});
const views = { home: homeView, search: searchView, folder: folderView, item: itemView };
nav = createNav(app, Object.fromEntries(Object.entries(views).map(([name, view]) => [name, guarded(view)])), { link });

// A new scan or a bookmark opened in this tab changes only the fragment, so the page does not reload.
addEventListener('hashchange', () => {
  // Back and forward reach entries of this page, which may hold an older address: the current one stays.
  if (history.state?.i !== undefined) return writeAddress();
  nav.adopt();
  const code = parseCode(location.hash);
  const identity = parseIdentity(location.hash);
  if (code || identity) follow({ code, identity });
  else writeAddress();
});

addEventListener('pagehide', () => link.suspend());
addEventListener('pageshow', () => link.resume());

showState(link.state);
follow(startRule(location.hash, store));
