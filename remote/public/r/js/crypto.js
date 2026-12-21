const encoder = new TextEncoder();
const decoder = new TextDecoder();
const IV_BYTES = 12;

export function toBase64Url(bytes) {
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
}

export function fromBase64Url(text) {
  const binary = atob(text.replaceAll('-', '+').replaceAll('_', '/'));
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

function cipher(room, direction, iv) {
  return { name: 'AES-GCM', iv, additionalData: encoder.encode(`${room}|${direction}`), tagLength: 128 };
}

function importKey(key, usage) {
  return crypto.subtle.importKey('raw', fromBase64Url(key), 'AES-GCM', false, [usage]);
}

export async function seal(key, room, direction, message, iv = crypto.getRandomValues(new Uint8Array(IV_BYTES))) {
  const plain = encoder.encode(JSON.stringify(message));
  const sealed = new Uint8Array(await crypto.subtle.encrypt(cipher(room, direction, iv), await importKey(key, 'encrypt'), plain));
  const box = new Uint8Array(iv.length + sealed.length);
  box.set(iv);
  box.set(sealed, iv.length);
  return toBase64Url(box);
}

export async function open(key, room, direction, box) {
  try {
    const bytes = fromBase64Url(box);
    const iv = bytes.subarray(0, IV_BYTES);
    const plain = await crypto.subtle.decrypt(cipher(room, direction, iv), await importKey(key, 'decrypt'), bytes.subarray(IV_BYTES));
    return JSON.parse(decoder.decode(plain));
  } catch {
    return null;
  }
}
