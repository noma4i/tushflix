import { DurableObject } from "cloudflare:workers";
import type { Env } from "./index";

const MAX_PHONES = 4;
const MAX_FRAME_BYTES = 64 * 1024;
const MAX_FRAMES_PER_SECOND = 20;
const MAX_KEY_ID_LENGTH = 64;
const ROOM_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const TV_TOKEN = /^Bearer ([A-Za-z0-9_-]{43})$/;
/** Seconds between TV pings; `hb` in the TV URL names it. */
const DEFAULT_TV_HEARTBEAT = 30;
const MIN_TV_HEARTBEAT = 5;
const MAX_TV_HEARTBEAT = 60;
const TV_SILENT_PERIODS = 2.5;

const CLOSE_UNSUPPORTED = 1003;
const CLOSE_POLICY = 1008;
const CLOSE_TOO_BIG = 1009;
const CLOSE_TV_REPLACED = 4001;
const CLOSE_TV_SILENT = 4002;
const CLOSE_ROOM_REMOVED = 4004;

/** `at` = accept time, `hb` = ping period in seconds. */
type Tv = { role: "tv"; at: number; hb: number };

/** Lives in the socket attachment, so it survives hibernation. `gone` = the leave was already announced. */
type Peer = (Tv | { role: "phone"; cid: number }) & { gone?: true };

type Stored = { token_hash: ArrayBuffer; seen: number; cid: number };

/**
 * One room: relays frames between 1 TV and up to 4 phones.
 * Storage holds the TV token hash, the last TV time and the last phone number; only a TV creates it.
 */
export class Room extends DurableObject<Env> {
  /** Lost on hibernation, which needs a quiet socket, so the window is over by then anyway. */
  private readonly rates = new WeakMap<WebSocket, { since: number; frames: number }>();

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  override async fetch(request: Request): Promise<Response> {
    const query = new URL(request.url).searchParams;
    if (query.get("r") === "phone") return this.joinPhone();
    const token = TV_TOKEN.exec(request.headers.get("Authorization") ?? "")?.[1];
    if (!token) return new Response(null, { status: 403 });
    // The only await before the room is read: everything after it runs without interleaving.
    const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token));
    return this.joinTv(hash, heartbeat(query.get("hb")));
  }

  override async webSocketMessage(socket: WebSocket, message: string | ArrayBuffer): Promise<void> {
    const peer = socket.deserializeAttachment() as Peer;
    if (peer.gone) return;
    if (this.floods(socket)) return this.drop(socket, CLOSE_POLICY, "rate");
    if (typeof message !== "string") return this.drop(socket, CLOSE_UNSUPPORTED, "text only");
    if (tooBig(message)) return this.drop(socket, CLOSE_TOO_BIG, "too big");
    const frame = parse(message);
    if (!frame) return;
    if (peer.role === "tv") this.toPhone(frame);
    else this.toTv(peer.cid, frame);
  }

  override async webSocketClose(socket: WebSocket): Promise<void> {
    await this.leave(socket);
  }

  override async webSocketError(socket: WebSocket): Promise<void> {
    await this.leave(socket);
  }

  override async alarm(): Promise<void> {
    const room = this.stored();
    if (!room) return;
    const seen = this.live("tv").length > 0 ? Date.now() : room.seen;
    if (Date.now() - seen < ROOM_TTL_MS) {
      await this.ctx.storage.setAlarm(seen + ROOM_TTL_MS);
      return;
    }
    for (const phone of this.live("phone")) phone.close(CLOSE_ROOM_REMOVED, "room removed");
    await this.ctx.storage.deleteAll();
  }

  private async joinTv(hash: ArrayBuffer, hb: number): Promise<Response> {
    const room = this.stored();
    if (!room) {
      this.ctx.storage.sql.exec(
        "CREATE TABLE room (id INTEGER PRIMARY KEY, token_hash BLOB NOT NULL, seen INTEGER NOT NULL, cid INTEGER NOT NULL)",
      );
      this.ctx.storage.sql.exec("INSERT INTO room VALUES (1, ?, 0, 0)", hash);
    } else if (!crypto.subtle.timingSafeEqual(room.token_hash, hash)) {
      return new Response(null, { status: 403 });
    }
    for (const old of this.live("tv")) {
      markGone(old);
      old.close(CLOSE_TV_REPLACED, "replaced");
    }
    const { client, server } = this.accept({ role: "tv", at: Date.now(), hb });
    for (const phone of this.live("phone")) {
      send(server, { e: "open", c: cidOf(phone) });
      send(phone, { e: "tv", on: true });
    }
    await this.touch();
    return new Response(null, { status: 101, webSocket: client });
  }

  private joinPhone(): Response {
    if (!this.stored()) return new Response(null, { status: 404 });
    // Before the new phone is accepted: a dead TV is reported to it by `hello` only.
    const tv = this.answeringTv();
    if (this.live("phone").length >= MAX_PHONES) return new Response(null, { status: 429 });
    // Never reused: a late TV answer for a phone that left must not reach a new one.
    const { cid } = this.ctx.storage.sql.exec<{ cid: number }>("UPDATE room SET cid = cid + 1 RETURNING cid").one();
    const { client, server } = this.accept({ role: "phone", cid });
    send(server, { e: "hello", c: cid, tv: tv !== undefined });
    if (tv) send(tv, { e: "open", c: cid });
    return new Response(null, { status: 101, webSocket: client });
  }

  private accept(peer: Peer): { client: WebSocket; server: WebSocket } {
    const [client, server] = Object.values(new WebSocketPair()) as [WebSocket, WebSocket];
    this.ctx.acceptWebSocket(server, [peer.role]);
    server.serializeAttachment(peer);
    return { client, server };
  }

  /** Forwards only the relay fields; anything else the phone sent stays here. */
  private toTv(cid: number, { k, b }: Record<string, unknown>): void {
    const tv = this.answeringTv();
    if (!tv || typeof k !== "string" || k.length > MAX_KEY_ID_LENGTH || typeof b !== "string") return;
    send(tv, { c: cid, k, b });
  }

  /**
   * The TV socket, if its pings still arrive. A silent one is closed here, on a phone's join or frame:
   * the server keeps no timer for it.
   */
  private answeringTv(): WebSocket | undefined {
    const tv = this.live("tv")[0];
    if (!tv) return undefined;
    const { at, hb } = tv.deserializeAttachment() as Tv;
    const heard = this.ctx.getWebSocketAutoResponseTimestamp(tv)?.getTime() ?? at;
    if (Date.now() - heard <= hb * TV_SILENT_PERIODS * 1000) return tv;
    // The leave is announced before `drop` returns; only the removal alarm is moved later.
    void this.drop(tv, CLOSE_TV_SILENT, "silent");
    return undefined;
  }

  private toPhone({ c, b, h, e }: Record<string, unknown>): void {
    const phone = this.live("phone").find((socket) => cidOf(socket) === c);
    if (!phone) return;
    if (typeof b === "string") send(phone, { b });
    else if (typeof h === "string") send(phone, { h });
    else if (e === "unknown") send(phone, { e });
  }

  private floods(socket: WebSocket): boolean {
    const now = Date.now();
    const rate = this.rates.get(socket);
    if (!rate || now - rate.since >= 1000) {
      this.rates.set(socket, { since: now, frames: 1 });
      return false;
    }
    rate.frames += 1;
    return rate.frames > MAX_FRAMES_PER_SECOND;
  }

  /** Announces the leave at once: a misbehaving peer may never finish the close handshake. */
  private async drop(socket: WebSocket, code: number, reason: string): Promise<void> {
    const left = this.leave(socket);
    socket.close(code, reason);
    await left;
  }

  private async leave(socket: WebSocket): Promise<void> {
    const peer = socket.deserializeAttachment() as Peer;
    if (peer.gone) return;
    markGone(socket);
    if (peer.role === "phone") {
      const tv = this.live("tv")[0];
      if (tv) send(tv, { e: "close", c: peer.cid });
      return;
    }
    if (this.live("tv").length > 0) return;
    for (const phone of this.live("phone")) send(phone, { e: "tv", on: false });
    await this.touch();
  }

  /** Records the TV time and moves the removal alarm after it. */
  private async touch(): Promise<void> {
    if (!this.stored()) return;
    const now = Date.now();
    this.ctx.storage.sql.exec("UPDATE room SET seen = ?", now);
    await this.ctx.storage.setAlarm(now + ROOM_TTL_MS);
  }

  /** Reads only: a room that no TV made stays without storage. */
  private stored(): Stored | undefined {
    const sql = this.ctx.storage.sql;
    if (sql.exec("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'room'").toArray().length === 0) return undefined;
    return sql.exec<Stored>("SELECT token_hash, seen, cid FROM room").toArray()[0];
  }

  private live(role: Peer["role"]): WebSocket[] {
    return this.ctx
      .getWebSockets(role)
      .filter((socket) => socket.readyState === WebSocket.READY_STATE_OPEN && !(socket.deserializeAttachment() as Peer).gone);
  }
}

/** `hb` of the TV URL: an integer from 5 to 60, anything else is the default. */
function heartbeat(value: string | null): number {
  const seconds = Number(value);
  return Number.isInteger(seconds) && seconds >= MIN_TV_HEARTBEAT && seconds <= MAX_TV_HEARTBEAT ? seconds : DEFAULT_TV_HEARTBEAT;
}

/** Only for sockets of `live("phone")`. */
function cidOf(phone: WebSocket): number {
  return (phone.deserializeAttachment() as { cid: number }).cid;
}

function markGone(socket: WebSocket): void {
  socket.serializeAttachment({ ...(socket.deserializeAttachment() as Peer), gone: true });
}

function send(socket: WebSocket, frame: object): void {
  socket.send(JSON.stringify(frame));
}

function tooBig(message: string): boolean {
  // A UTF-16 unit is at most 3 UTF-8 bytes, so most frames need no encoding.
  if (message.length > MAX_FRAME_BYTES) return true;
  return message.length * 3 > MAX_FRAME_BYTES && new TextEncoder().encode(message).byteLength > MAX_FRAME_BYTES;
}

function parse(message: string): Record<string, unknown> | undefined {
  try {
    const value: unknown = JSON.parse(message);
    return typeof value === "object" && value !== null ? (value as Record<string, unknown>) : undefined;
  } catch {
    return undefined;
  }
}
