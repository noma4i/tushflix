import type { Room } from "./room";
import { stars, type Stars } from "./stars";

export { Room } from "./room";
export { Stars } from "./stars";

export interface Env {
  ROOM: DurableObjectNamespace<Room>;
  STARS: DurableObjectNamespace<Stars>;
  /** Set only in .dev.vars: lets a phone page on localhost connect. */
  ALLOW_LOCALHOST?: string;
}

const SOCKET_PATH = /^\/api\/ws\/([A-Za-z0-9_-]{22})$/;
const SITE_ORIGIN = "https://tushflix.noma4i.com";
const LOCAL_ORIGIN = /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/;

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname === "/api/stars") return stars(request, env);
    const room = SOCKET_PATH.exec(url.pathname)?.[1];
    const role = url.searchParams.get("r");
    if (!room || (role !== "tv" && role !== "phone")) return new Response(null, { status: 404 });
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") return new Response(null, { status: 426 });
    if (role === "phone" && !allowedOrigin(request.headers.get("Origin"), env)) return new Response(null, { status: 403 });
    return env.ROOM.get(env.ROOM.idFromName(room)).fetch(request);
  },
};

function allowedOrigin(origin: string | null, env: Env): boolean {
  if (origin === null) return false;
  return origin === SITE_ORIGIN || (Boolean(env.ALLOW_LOCALHOST) && LOCAL_ORIGIN.test(origin));
}
