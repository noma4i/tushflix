import { describe, expect, it, vi } from "vitest";
// @ts-expect-error the phone page is plain JavaScript
import { open } from "../public/r/js/crypto.js";
// @ts-expect-error the phone page is plain JavaScript
import { Link } from "../public/r/js/link.js";
// @ts-expect-error the phone page is plain JavaScript
import { createStore } from "../public/r/js/store.js";

const KEY = "AAECAwQFBgcICQoLDA0ODw";
const HERE = { room: "A".repeat(22), id: "B".repeat(11), key: KEY };
const AWAY = { room: "C".repeat(22), id: "D".repeat(11), key: KEY };
const NEWER = { room: HERE.room, id: "E".repeat(11), key: KEY };

function memory(initial?: object) {
  const data = new Map<string, string>(initial ? [["tushflix.remote", JSON.stringify(initial)]] : []);
  return {
    getItem: (key: string) => data.get(key) ?? null,
    setItem: (key: string, value: string) => void data.set(key, value),
    removeItem: (key: string) => void data.delete(key),
  };
}

/** One page with an open socket and a TV session. */
function page(storage: ReturnType<typeof memory>, code: { room: string; pairKey: string } | null) {
  const sent: string[] = [];
  let socket: { onmessage?: (event: { data: string }) => void } = {};
  class Socket {
    readyState = 1;
    onmessage?: (event: { data: string }) => void;
    constructor() {
      socket = this;
    }
    send(data: string) {
      if (data !== "ping") sent.push(data);
    }
    close() {}
  }
  const link = new Link({
    store: createStore(storage),
    name: "iPhone",
    url: () => "ws://test",
    WebSocket: Socket,
    document: { hidden: false, addEventListener() {} },
    onState() {},
    onIdentity() {},
  });
  link.start(code);
  const receive = (frame: object) => socket.onmessage?.({ data: JSON.stringify(frame) });
  receive({ e: "hello", c: 1, tv: true });
  receive({ h: "sid1" });
  return { link, sent, receive };
}

describe("pairing of a phone that already has an identity", () => {
  it.each([
    { name: "identity of the same room", storage: memory(HERE), was: { was: HERE.id } },
    { name: "identity of another room", storage: memory(AWAY), was: {} },
    { name: "empty storage", storage: memory(), was: {} },
  ])("$name", async ({ storage, was }) => {
    const { link, sent } = page(storage, { room: HERE.room, pairKey: KEY });

    await vi.waitFor(() => expect(sent).toHaveLength(1));
    const message = await open(KEY, HERE.room, "p2t", JSON.parse(sent[0]).b);
    link.suspend();

    expect(message).toEqual({ s: "sid1", n: 1, m: "pair", name: "iPhone", ...was });
  });

  it("an old tab told unknown leaves the newer identity in the storage", async () => {
    const storage = memory(HERE);
    const old = page(storage, null);
    await vi.waitFor(() => expect(old.link.state).toBe("ready"));
    createStore(storage).save(NEWER);

    old.receive({ e: "unknown" });
    await vi.waitFor(() => expect(old.link.state).toBe("denied"));

    expect(createStore(storage).load()).toEqual(NEWER);
  });
});
