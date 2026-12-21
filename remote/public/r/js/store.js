const KEY = 'tushflix.remote';
const CODE = /^#([A-Za-z0-9_-]{22})\.([A-Za-z0-9_-]{22})$/;

export function parseCode(hash) {
  const match = CODE.exec(hash);
  return match ? { room: match[1], pairKey: match[2] } : null;
}

export function createStore(storage) {
  return {
    load() {
      try {
        const saved = JSON.parse(storage.getItem(KEY));
        return saved?.room && saved.id && saved.key ? saved : null;
      } catch {
        return null;
      }
    },
    save(pairing) {
      storage.setItem(KEY, JSON.stringify(pairing));
    },
    clear() {
      storage.removeItem(KEY);
    },
  };
}
