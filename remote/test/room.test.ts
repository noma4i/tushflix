import { evictDurableObject, runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { env, exports } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import worker, { type Env } from "../src/index";

declare global {
  namespace Cloudflare {
    interface Env {
      ROOM: import("../src/index").Env["ROOM"];
      STARS: import("../src/index").Env["STARS"];
    }
    interface GlobalProps {
      mainModule: typeof import("../src/index");
    }
  }
}

const SITE = "https://tushflix.noma4i.com";

function random(bytes: number): string {
  const raw = crypto.getRandomValues(new Uint8Array(bytes));
  return btoa(String.fromCharCode(...raw)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function newRoom() {
  return { id: random(16), token: random(32) };
}

function stubOf(room: string) {
  return env.ROOM.get(env.ROOM.idFromName(room));
}

function upgrade(path: string, headers: Record<string, string> = {}): Request {
  return new Request(`${SITE}${path}`, { headers: { Upgrade: "websocket", ...headers } });
}

class Client {
  private readonly queue: unknown[] = [];
  private waiting: ((frame: unknown) => void) | undefined;
  readonly closed: Promise<number>;

  constructor(readonly socket: WebSocket) {
    socket.accept();
    socket.addEventListener("message", (event) => {
      const data = event.data as string;
      const frame: unknown = data === "pong" ? data : JSON.parse(data);
      if (this.waiting) this.waiting(frame);
      else this.queue.push(frame);
      this.waiting = undefined;
    });
    this.closed = new Promise((resolve) => socket.addEventListener("close", (event) => resolve(event.code)));
  }

  next(): Promise<unknown> {
    if (this.queue.length > 0) return Promise.resolve(this.queue.shift());
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error("no frame in 2 s")), 2000);
      this.waiting = (frame) => {
        clearTimeout(timer);
        resolve(frame);
      };
    });
  }

  send(frame: object | string): void {
    this.socket.send(typeof frame === "string" ? frame : JSON.stringify(frame));
  }
}

function tvRequest(room: string, token: string, query = ""): Promise<Response> {
  return exports.default.fetch(upgrade(`/api/ws/${room}?r=tv${query}`, { Authorization: `Bearer ${token}` }));
}

function phoneRequest(room: string): Promise<Response> {
  return exports.default.fetch(upgrade(`/api/ws/${room}?r=phone`, { Origin: SITE }));
}

async function joined(response: Promise<Response>): Promise<Client> {
  const { status, webSocket } = await response;
  expect(status).toBe(101);
  return new Client(webSocket!);
}

const tv = (room: { id: string; token: string }, query?: string) => joined(tvRequest(room.id, room.token, query));

/** Moves the accept time of the TV socket into the past: the clock of the room cannot be moved. */
function ageTv(room: string, seconds: number): Promise<void> {
  return runInDurableObject(stubOf(room), (_, state) => {
    const socket = state.getWebSockets("tv")[0]!;
    const peer = socket.deserializeAttachment() as { at: number };
    socket.serializeAttachment({ ...peer, at: Date.now() - seconds * 1000 });
  });
}

/** A phone that already read its hello; the TV, if given, already read the open. */
async function phone(room: string, expected: { c: number; tv?: Client }): Promise<Client> {
  const client = await joined(phoneRequest(room));
  expect(await client.next()).toEqual({ e: "hello", c: expected.c, tv: expected.tv !== undefined });
  if (expected.tv) expect(await expected.tv.next()).toEqual({ e: "open", c: expected.c });
  return client;
}

describe("worker", () => {
  const room = random(16);

  it.each([
    ["short room", `/api/ws/${room.slice(1)}?r=phone`, {}, 404],
    ["bad alphabet", `/api/ws/${room.slice(1)}=?r=phone`, {}, 404],
    ["other api path", "/api/rooms", {}, 404],
    ["no role", `/api/ws/${room}`, {}, 404],
    ["no upgrade", `/api/ws/${room}?r=phone`, { Upgrade: "h2c" }, 426],
    ["phone without origin", `/api/ws/${room}?r=phone`, {}, 403],
    ["foreign origin", `/api/ws/${room}?r=phone`, { Origin: "https://example.com" }, 403],
    ["localhost in production", `/api/ws/${room}?r=phone`, { Origin: "http://localhost:8787" }, 403],
    ["tv without token", `/api/ws/${room}?r=tv`, {}, 403],
  ] as [string, string, Record<string, string>, number][])("refuses %s", async (_, path, headers, status) => {
    expect((await exports.default.fetch(upgrade(path, headers))).status).toBe(status);
  });

  it("lets localhost in only with the dev var", async () => {
    const request = upgrade(`/api/ws/${room}?r=phone`, { Origin: "http://localhost:8787" });
    const dev: Env = { ROOM: env.ROOM, STARS: env.STARS, ALLOW_LOCALHOST: "1" };
    expect((await worker.fetch(request, dev)).status).toBe(404);
  });
});

describe("room", () => {
  it("answers 404 to a phone of an unknown room and writes nothing", async () => {
    const { id } = newRoom();
    expect((await phoneRequest(id)).status).toBe(404);
    await runInDurableObject(stubOf(id), async (_, state) => {
      expect(state.storage.sql.exec("SELECT name FROM sqlite_master WHERE name = 'room'").toArray()).toEqual([]);
      expect(await state.storage.getAlarm()).toBeNull();
    });
  });

  it("is made by the first TV and refuses another token", async () => {
    const room = newRoom();
    await tv(room);
    expect((await tvRequest(room.id, random(32))).status).toBe(403);
  });

  it("routes both ways by cid and forwards only relay fields", async () => {
    const room = newRoom();
    const screen = await tv(room);
    const first = await phone(room.id, { c: 1, tv: screen });
    const second = await phone(room.id, { c: 2, tv: screen });

    first.send({ k: "p", b: "one", c: 2, e: "unknown", token: "secret" });
    expect(await screen.next()).toEqual({ c: 1, k: "p", b: "one" });
    second.send("not json");
    second.send({ k: "id" });
    second.send({ k: "id", b: "two" });
    expect(await screen.next()).toEqual({ c: 2, k: "id", b: "two" });

    screen.send({ c: 2, h: "sid", extra: "x" });
    screen.send({ c: 1, b: "answer", k: "id", extra: "x" });
    screen.send({ c: 1, e: "other" });
    screen.send({ c: 1, e: "unknown" });
    screen.send({ c: 2, b: "last" });
    expect(await first.next()).toEqual({ b: "answer" });
    expect(await first.next()).toEqual({ e: "unknown" });
    expect(await second.next()).toEqual({ h: "sid" });
    expect(await second.next()).toEqual({ b: "last" });
  });

  it("tells each side who is there, and a new TV replaces the old one", async () => {
    const room = newRoom();
    const old = await tv(room);
    const first = await phone(room.id, { c: 1, tv: old });

    const screen = await tv(room);
    expect(await old.closed).toBe(4001);
    expect(await screen.next()).toEqual({ e: "open", c: 1 });
    expect(await first.next()).toEqual({ e: "tv", on: true });

    const second = await phone(room.id, { c: 2, tv: screen });
    second.socket.close(1000);
    expect(await screen.next()).toEqual({ e: "close", c: 2 });

    screen.socket.close(1000);
    expect(await first.next()).toEqual({ e: "tv", on: false });
    await phone(room.id, { c: 3 });
  });

  it("refuses the 5th phone until one leaves", async () => {
    const room = newRoom();
    const screen = await tv(room);
    const phones: Client[] = [];
    for (let c = 1; c <= 4; c++) phones.push(await phone(room.id, { c, tv: screen }));
    expect((await phoneRequest(room.id)).status).toBe(429);

    phones[0]!.socket.close(1000);
    expect(await screen.next()).toEqual({ e: "close", c: 1 });
    await phone(room.id, { c: 5, tv: screen });
  });

  it.each([
    ["more than 64 KB", "x".repeat(64 * 1024 + 1), 1009],
    ["more than 64 KB in UTF-8", "\u00e9".repeat(40_000), 1009],
  ])("closes a phone that sends %s", async (_, frame, code) => {
    const room = newRoom();
    const screen = await tv(room);
    const sender = await phone(room.id, { c: 1, tv: screen });
    sender.send(frame);
    expect(await sender.closed).toBe(code);
    expect(await screen.next()).toEqual({ e: "close", c: 1 });
  });

  it("forwards a frame of exactly 64 KB", async () => {
    const room = newRoom();
    const screen = await tv(room);
    const sender = await phone(room.id, { c: 1, tv: screen });
    const b = "x".repeat(64 * 1024 - JSON.stringify({ k: "p", b: "" }).length);
    sender.send({ k: "p", b });
    expect(await screen.next()).toEqual({ c: 1, k: "p", b });
  });

  it("closes a phone at the 21st frame of a second", async () => {
    const room = newRoom();
    const screen = await tv(room);
    const sender = await phone(room.id, { c: 1, tv: screen });
    for (let n = 1; n <= 21; n++) sender.send({ k: "p", b: String(n) });
    for (let n = 1; n <= 20; n++) expect(await screen.next()).toEqual({ c: 1, k: "p", b: String(n) });
    expect(await screen.next()).toEqual({ e: "close", c: 1 });
    expect(await sender.closed).toBe(1008);
  });

  it("keeps cid and pings through hibernation", async () => {
    const room = newRoom();
    const screen = await tv(room);
    const sender = await phone(room.id, { c: 1, tv: screen });
    await evictDurableObject(stubOf(room.id));

    sender.send("ping");
    expect(await sender.next()).toBe("pong");
    sender.send({ k: "p", b: "after" });
    expect(await screen.next()).toEqual({ c: 1, k: "p", b: "after" });
    screen.send({ c: 1, b: "back" });
    expect(await sender.next()).toEqual({ b: "back" });
    await phone(room.id, { c: 2, tv: screen });
  });

  it.each([
    ["no hb", "", 74, 76],
    ["hb=10", "&hb=10", 24, 26],
    ["hb=5", "&hb=5", 11, 14],
    ["hb=60", "&hb=60", 149, 151],
    ["hb under 5", "&hb=4", 74, 76],
    ["hb over 60", "&hb=61", 74, 76],
    ["hb not an integer", "&hb=10.5", 74, 76],
  ])("with %s drops the TV only after 2.5 silent periods", async (_, query, alive, dead) => {
    const room = newRoom();
    const screen = await tv(room, query);
    await ageTv(room.id, alive);
    await phone(room.id, { c: 1, tv: screen });

    await ageTv(room.id, dead);
    await phone(room.id, { c: 2 });
    expect(await screen.closed).toBe(4002);
  });

  it("tells a phone of a silent TV on its next frame, and a new TV takes over", async () => {
    const room = newRoom();
    const old = await tv(room, "&hb=10");
    const first = await phone(room.id, { c: 1, tv: old });
    await evictDurableObject(stubOf(room.id));
    await ageTv(room.id, 26);

    first.send({ k: "p", b: "lost" });
    expect(await first.next()).toEqual({ e: "tv", on: false });
    expect(await old.closed).toBe(4002);

    const screen = await tv(room, "&hb=10");
    expect(await screen.next()).toEqual({ e: "open", c: 1 });
    expect(await first.next()).toEqual({ e: "tv", on: true });
    first.send({ k: "p", b: "again" });
    expect(await screen.next()).toEqual({ c: 1, k: "p", b: "again" });
  });

  it("keeps a TV that pinged lately", async () => {
    const room = newRoom();
    const screen = await tv(room, "&hb=10");
    screen.send("ping");
    expect(await screen.next()).toBe("pong");
    await ageTv(room.id, 3600);

    const sender = await phone(room.id, { c: 1, tv: screen });
    sender.send({ k: "p", b: "one" });
    expect(await screen.next()).toEqual({ c: 1, k: "p", b: "one" });
  });

  it("is removed by the alarm only after 30 days without the TV", async () => {
    const room = newRoom();
    const stub = stubOf(room.id);
    const age = (days: number) =>
      runInDurableObject(stub, (_, state) => {
        state.storage.sql.exec("UPDATE room SET seen = ?", Date.now() - days * 86_400_000);
      });
    const screen = await tv(room);
    const watcher = await phone(room.id, { c: 1, tv: screen });

    await age(31);
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    screen.send({ c: 1, b: "still here" });
    expect(await watcher.next()).toEqual({ b: "still here" });

    screen.socket.close(1000);
    expect(await watcher.next()).toEqual({ e: "tv", on: false });
    await age(29);
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    await phone(room.id, { c: 2 });

    await age(31);
    expect(await runDurableObjectAlarm(stub)).toBe(true);
    expect(await watcher.closed).toBe(4004);
    expect((await phoneRequest(room.id)).status).toBe(404);
  });
});
