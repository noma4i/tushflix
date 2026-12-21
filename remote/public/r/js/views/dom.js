import t from '../config/locales/ru.js';

export function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

export function button(className, text, onClick) {
  const node = el('button', className, text);
  node.type = 'button';
  node.addEventListener('click', () => onClick(node));
  return node;
}

export function icon(name, className) {
  const node = el('img', className);
  node.src = `icons/${name}.svg`;
  node.alt = '';
  return node;
}

export function image(url, className) {
  const node = el('img', className);
  node.alt = '';
  node.loading = 'lazy';
  node.decoding = 'async';
  node.referrerPolicy = 'no-referrer';
  if (url?.startsWith('https://')) node.src = url;
  return node;
}

export function backButton(nav) {
  const node = button('icon-button', undefined, () => nav.back());
  node.ariaLabel = t.back;
  node.append(icon('back'));
  return node;
}

export function failure(retry) {
  const node = el('div', 'note');
  node.append(el('p', '', t.loadFailed), button('button', t.retry, retry));
  return node;
}

/** Fills the box from one request; resume() repeats a failed request. */
export function loadInto(box, fetchData, render) {
  let failed = false;
  async function run() {
    failed = false;
    box.replaceChildren(el('p', 'note', t.loading));
    try {
      const data = await fetchData();
      box.replaceChildren();
      render(data);
    } catch {
      failed = true;
      box.replaceChildren(failure(run));
    }
  }
  run();
  return {
    resume() {
      if (failed) run();
    },
  };
}

let toastTimer;

export function toast(text) {
  const node = document.getElementById('toast');
  node.textContent = text;
  node.classList.add('shown');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => node.classList.remove('shown'), 2500);
}
