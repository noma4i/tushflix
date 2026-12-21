import { afterEach, describe, expect, it, vi } from "vitest";
// @ts-expect-error the phone page is plain JavaScript
import t from "../public/r/js/config/locales/ru.js";
// @ts-expect-error the phone page is plain JavaScript
import { open, seal } from "../public/r/js/crypto.js";
// @ts-expect-error the phone page is plain JavaScript
import { createStore, deviceName, identityHash, startRule } from "../public/r/js/store.js";

type Route = { v: string };
type Nav = { go(route: Route): void; back(): void };

const views = vi.hoisted(() => ({ nav: undefined as unknown }));
const view = vi.hoisted(() => (_route: unknown, context: { nav: unknown }) => {
  views.nav = context.nav;
  return { el: {} };
});

vi.mock("../public/r/js/views/home.js", () => ({ homeView: view }));
vi.mock("../public/r/js/views/search.js", () => ({ searchView: view }));
vi.mock("../public/r/js/views/folder.js", () => ({ folderView: view }));
vi.mock("../public/r/js/views/item.js", () => ({ itemView: view }));
vi.mock("../public/r/js/views/dom.js", () => ({ failure: () => ({}) }));

const PAIR_KEY = "AAECAwQFBgcICQoLDA0ODw";
const HOME = { room: "A".repeat(22), id: "B".repeat(11), key: PAIR_KEY };
const AWAY = { room: "C".repeat(22), id: "D".repeat(11), key: PAIR_KEY };
const CODE = `#${HOME.room}.${PAIR_KEY}`;
const IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X) AppleWebKit/605.1.15 Version/19.0 Mobile/15E148 Safari/604.1";

function memory(initial?: object) {
  const data = new Map<string, string>(initial ? [["tushflix.remote", JSON.stringify(initial)]] : []);
  return {
    data,
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => void data.set(key, value),
    removeItem: (key: string) => void data.delete(key),
  };
}

function broken() {
  const fail = () => {
    throw new Error("SecurityError");
  };
  return { data: new Map<string, string>(), getItem: fail, setItem: fail, removeItem: fail };
}

describe("start rule", () => {
  const at = identityHash(HOME) as string;
  const code = { code: { room: HOME.room, pairKey: PAIR_KEY } };

  it.each([
    { name: "QR code over an empty storage", hash: CODE, storage: memory(), expected: code },
    { name: "QR code over a paired storage", hash: CODE, storage: memory(AWAY), expected: code },
    { name: "identity in the address, empty storage", hash: at, storage: memory(), expected: { identity: HOME } },
    { name: "address of another TV wins", hash: at, storage: memory(AWAY), expected: { identity: HOME } },
    { name: "no address, stored identity", hash: "", storage: memory(AWAY), expected: { identity: AWAY } },
    { name: "broken address, stored identity", hash: at.slice(0, -1), storage: memory(AWAY), expected: { identity: AWAY } },
    { name: "broken address, empty storage", hash: "#k.x.y.z", storage: memory(), expected: {} },
    { name: "nothing at all", hash: "", storage: memory(), expected: {} },
    { name: "storage throws, identity in the address", hash: at, storage: broken(), expected: { identity: HOME } },
    { name: "storage throws, no address", hash: "", storage: broken(), expected: {} },
    { name: "no storage at all", hash: "", storage: null, expected: {} },
  ])("$name", ({ hash, storage, expected }) => {
    expect(startRule(hash, createStore(storage))).toEqual(expected);
  });

  it.each([
    { userAgent: IPHONE, name: "iPhone, Safari" },
    { userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 19_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148", name: "iPhone, Safari" },
    { userAgent: "Mozilla/5.0 (Linux; Android 16; K) AppleWebKit/537.36 Chrome/143.0 Mobile Safari/537.36", name: "Android, Chrome" },
    { userAgent: "Mozilla/5.0 (Android 16; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0", name: "Android, Firefox" },
    { userAgent: "curl/8", name: "Browser" },
  ])("phone name $name", ({ userAgent, name }) => {
    expect(deviceName(userAgent)).toBe(name);
  });
});

/** The browser around main.js: one tab with its history, its storage and the sockets it opens. */
async function load(hash: string, storage: ReturnType<typeof memory>) {
  const listeners = new Map<string, (() => void)[]>();
  const listen = (type: string, listener: () => void) => void listeners.set(type, [...(listeners.get(type) ?? []), listener]);
  const emit = (type: string) => listeners.get(type)?.forEach((listener) => listener());

  const entries: { hash: string; state: unknown }[] = [{ hash, state: null }];
  let index = 0;
  const hashOf = (url?: string) => {
    if (url === undefined) return entries[index].hash;
    return url.includes("#") ? url.slice(url.indexOf("#")) : "";
  };
  const move = (change: () => void) => {
    const before = entries[index].hash;
    change();
    emit("popstate");
    if (entries[index].hash !== before) emit("hashchange");
  };
  const history = {
    get state() {
      return entries[index].state;
    },
    replaceState(state: unknown, _title: string, url?: string) {
      entries[index] = { hash: hashOf(url), state };
    },
    pushState(state: unknown, _title: string, url?: string) {
      entries.splice(index + 1, Infinity, { hash: hashOf(url), state });
      index++;
    },
    back: () => move(() => index--),
    forward: () => move(() => index++),
  };

  const sockets: Socket[] = [];
  class Socket {
    readyState = 0;
    sent: string[] = [];
    onopen?: () => void;
    onmessage?: (event: { data: string }) => void;
    constructor(readonly url: string) {
      sockets.push(this);
    }
    send(data: string) {
      this.sent.push(data);
    }
    close() {
      this.readyState = 3;
    }
    open() {
      this.readyState = 1;
      this.onopen?.();
    }
    receive(frame: object | string) {
      this.onmessage?.({ data: typeof frame === "string" ? frame : JSON.stringify(frame) });
    }
  }

  const element = () => ({ textContent: "", hidden: false, classList: { toggle() {} }, replaceChildren() {} });
  const elements = new Map<string, ReturnType<typeof element>>();
  const byId = (id: string) => {
    const found = elements.get(id) ?? element();
    elements.set(id, found);
    return found;
  };
  const document = { getElementById: byId, createElement: element, activeElement: null, hidden: false, addEventListener: listen };

  vi.stubGlobal("document", document);
  vi.stubGlobal("history", history);
  vi.stubGlobal("location", {
    get hash() {
      return entries[index].hash;
    },
    pathname: "/r/",
    protocol: "https:",
    host: "example.test",
  });
  vi.stubGlobal("localStorage", storage);
  vi.stubGlobal("navigator", { userAgent: IPHONE });
  vi.stubGlobal("addEventListener", listen);
  vi.stubGlobal("scrollTo", () => {});
  vi.stubGlobal("scrollY", 0);
  vi.stubGlobal("WebSocket", Socket);
  vi.resetModules();
  // @ts-expect-error the phone page is plain JavaScript
  await import("../public/r/js/main.js");

  return {
    history,
    socket: () => sockets[sockets.length - 1],
    /** The title of the state screen; the connecting screen has none, so ready has its own word. */
    title: () => (byId("status").hidden ? "ready" : byId("status-title").textContent),
    address: () => entries[index].hash,
    /** A link or a scan opened in this tab. */
    openAddress: (next: string) =>
      move(() => {
        entries.splice(index + 1, Infinity, { hash: next, state: null });
        index++;
      }),
    visibility(hidden: boolean) {
      document.hidden = hidden;
      emit("visibilitychange");
    },
  };
}

type Page = Awaited<ReturnType<typeof load>>;

const titled = (page: Page, title: string) => vi.waitFor(() => expect(page.title()).toBe(title));
const ready = (page: Page) => titled(page, "ready");

/** The server and the TV up to the session. */
function greet(page: Page) {
  page.socket().open();
  page.socket().receive({ e: "hello", c: 1, tv: true });
  page.socket().receive({ h: "sid" });
}

describe("bookmark", () => {
  afterEach(() => vi.unstubAllGlobals());

  it.each([
    { name: "a working storage", storage: memory() },
    { name: "a storage that throws", storage: broken() },
  ])("pairs by the QR code into an address with the identity, $name", async ({ storage }) => {
    const page = await load(CODE, storage);
    greet(page);
    const sent = () => page.socket().sent.filter((frame) => frame !== "ping");
    await vi.waitFor(() => expect(sent()).toHaveLength(1));
    const request = JSON.parse(sent()[0]);
    expect(await open(PAIR_KEY, HOME.room, "p2t", request.b)).toMatchObject({ m: "pair", name: "iPhone, Safari" });

    const paired = { s: "sid", n: 1, m: "paired", id: HOME.id, key: HOME.key, tv: "TV" };
    page.socket().receive({ b: await seal(PAIR_KEY, HOME.room, "t2p", paired) });
    await ready(page);
    expect(page.address()).toBe(identityHash(HOME));
  });

  it("waits for a TV that is off and connects by itself, from the address alone", async () => {
    const storage = memory();
    const page = await load(identityHash(HOME), storage);
    expect(page.socket().url).toBe(`wss://example.test/api/ws/${HOME.room}?r=phone`);
    expect(JSON.parse(storage.data.get("tushflix.remote")!)).toEqual(HOME);
    page.socket().open();
    page.socket().receive({ e: "hello", c: 1, tv: false });
    await titled(page, t.offTitle);
    page.visibility(true);
    page.visibility(false);
    page.socket().receive("pong");
    page.socket().receive({ e: "tv", on: true });
    page.socket().receive({ h: "sid" });
    await ready(page);
  });

  it("completes the address from the storage and keeps it between the views", async () => {
    const page = await load("", memory(HOME));
    expect(page.address()).toBe(identityHash(HOME));
    greet(page);
    await ready(page);
    const nav = views.nav as Nav;
    nav.go({ v: "search" });
    expect(page.address()).toBe(identityHash(HOME));
    nav.back();
    expect(page.address()).toBe(identityHash(HOME));
    page.history.forward();
    expect(page.address()).toBe(identityHash(HOME));
  });

  it("switches to an identity opened in the tab, and Back keeps it", async () => {
    const storage = memory(HOME);
    const page = await load("", storage);
    greet(page);
    await ready(page);
    const nav = views.nav as Nav;
    nav.go({ v: "search" });

    page.openAddress(identityHash(AWAY));
    expect(page.socket().url).toContain(AWAY.room);
    greet(page);
    await ready(page);
    nav.go({ v: "item" });
    nav.back();
    nav.back();
    nav.back();
    expect(page.address()).toBe(identityHash(AWAY));
    expect(page.socket().url).toContain(AWAY.room);
    expect(JSON.parse(storage.data.get("tushflix.remote")!)).toEqual(AWAY);
  });

  it("forgets an identity the TV removed, in the address and in the storage", async () => {
    const storage = memory(HOME);
    const page = await load(identityHash(HOME), storage);
    page.socket().open();
    page.socket().receive({ e: "unknown" });
    await titled(page, t.deniedTitle);
    expect(page.address()).toBe("");
    expect(storage.data.size).toBe(0);

    const reloaded = await load(page.address(), storage);
    expect(reloaded.title()).toBe(t.scanTitle);
  });
});
