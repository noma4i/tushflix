const KEY = 'tushflix.remote';
const CODE = /^#([A-Za-z0-9_-]{22})\.([A-Za-z0-9_-]{22})$/;
// Room 16 bytes, phone id 8, phone key 16: base64url without padding.
const IDENTITY = /^#k\.([A-Za-z0-9_-]{22})\.([A-Za-z0-9_-]{11})\.([A-Za-z0-9_-]{22})$/;
const DEVICES = [['iPhone', 'iPhone'], ['iPad', 'iPad'], ['Android', 'Android'], ['Macintosh', 'Mac'], ['Windows', 'Windows']];
// Order matters: most browsers also carry the names of Chrome and Safari.
const BROWSERS = [
  [/EdgiOS|EdgA|Edg\//, 'Edge'],
  [/OPiOS|OPR\//, 'Opera'],
  [/YaBrowser/, 'Yandex'],
  [/SamsungBrowser/, 'Samsung'],
  [/FxiOS|Firefox/, 'Firefox'],
  [/CriOS|Chrome/, 'Chrome'],
];

export function parseCode(hash) {
  const match = CODE.exec(hash);
  return match ? { room: match[1], pairKey: match[2] } : null;
}

export function parseIdentity(hash) {
  const match = IDENTITY.exec(hash);
  return match ? { room: match[1], id: match[2], key: match[3] } : null;
}

export function identityHash({ room, id, key }) {
  return `#k.${room}.${id}.${key}`;
}

/** What the page does with its address: pair by the QR code, go on as a paired phone, or ask for a scan. */
export function startRule(hash, store) {
  const code = parseCode(hash);
  if (code) return { code };
  const identity = parseIdentity(hash) ?? store.load();
  return identity ? { identity } : {};
}

/** The name the TV shows for this phone. A home screen icon of iOS does not name its browser: it is Safari. */
export function deviceName(userAgent) {
  const device = DEVICES.find(([mark]) => userAgent.includes(mark))?.[1];
  const browser = BROWSERS.find(([mark]) => mark.test(userAgent))?.[1] ?? (userAgent.includes('AppleWebKit') ? 'Safari' : undefined);
  return [device, browser].filter(Boolean).join(', ') || 'Browser';
}

/** The identity of this page lives in memory; the storage is a copy that may be empty, erased or closed. */
export function createStore(storage) {
  let held;

  function saved() {
    try {
      const value = JSON.parse(storage.getItem(KEY));
      return value?.room && value.id && value.key ? value : null;
    } catch {
      return null;
    }
  }

  function copy(action) {
    try {
      action();
    } catch {
      // The address still carries the identity.
    }
  }

  return {
    load() {
      if (held === undefined) held = saved() ?? undefined;
      return held ?? null;
    },
    save(pairing) {
      held = pairing;
      copy(() => storage.setItem(KEY, JSON.stringify(pairing)));
    },
    clear() {
      const gone = held;
      held = null;
      // Another tab of this browser may have stored a newer identity since: that one stays.
      const stored = saved();
      if (stored?.id === gone?.id && stored?.room === gone?.room) copy(() => storage.removeItem(KEY));
    },
  };
}
