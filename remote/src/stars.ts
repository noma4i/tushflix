/**
 * Star count of the repository for the promo page, so the browser of a visitor never contacts GitHub.
 * 1 Durable Object owns the count for the whole site: it asks GitHub once an hour, once in 10 minutes after an error,
 * and keeps the last good count. The edge cache of each location keeps its answer for 10 minutes.
 */

import { DurableObject } from "cloudflare:workers";
import type { Env } from "./index";

const REPOSITORY_URL = "https://api.github.com/repos/noma4i/tushflix";
export const STARS_NAME = "site";
const GITHUB_TIMEOUT_MS = 5_000;
const AFTER_SUCCESS_MS = 60 * 60 * 1000;
const AFTER_FAILURE_MS = 10 * 60 * 1000;
const EDGE_SECONDS = 600;
const BROWSER_SECONDS = 600;
const STATE_KEY = "state";

/** `result` = "ok", "status <code>", "timeout", "network" or "body". */
type Attempt = { result: string; count?: number };

type State = { count?: number; succeededAt?: number; attemptedAt: number; result: string };

export type Answer = { stars: number | null; attempt: string };

export class Stars extends DurableObject<Env> {
  private running: Promise<State> | undefined;

  async read(): Promise<Answer> {
    let state = this.ctx.storage.kv.get<State>(STATE_KEY);
    if (!state || Date.now() - state.attemptedAt >= (state.result === "ok" ? AFTER_SUCCESS_MS : AFTER_FAILURE_MS)) {
      // All callers that find the attempt due share 1 GitHub request.
      this.running ??= this.refresh().finally(() => (this.running = undefined));
      state = await this.running;
    }
    return { stars: state.count ?? null, attempt: state.result };
  }

  private async refresh(): Promise<State> {
    const { result, count } = await askGitHub();
    const now = Date.now();
    const last = this.ctx.storage.kv.get<State>(STATE_KEY);
    const state: State =
      count === undefined
        ? { count: last?.count, succeededAt: last?.succeededAt, attemptedAt: now, result }
        : { count, succeededAt: now, attemptedAt: now, result };
    this.ctx.storage.kv.put(STATE_KEY, state);
    return state;
  }
}

export async function stars(request: Request, env: Env): Promise<Response> {
  if (request.method !== "GET") return new Response(null, { status: 405, headers: { Allow: "GET" } });
  // A fixed key: a query string must not get past the cache.
  const key = new URL("/api/stars", request.url).toString();
  const cached = await caches.default.match(key);
  if (cached) return forBrowser(cached);
  let answer: Answer;
  try {
    answer = await env.STARS.getByName(STARS_NAME).read();
  } catch {
    return Response.json({ stars: null }, { headers: { "Cache-Control": "no-store" } });
  }
  const fresh = Response.json(
    { stars: answer.stars },
    { headers: { "Cache-Control": `max-age=${EDGE_SECONDS}`, "X-Stars-Attempt": answer.attempt } },
  );
  await caches.default.put(key, fresh.clone());
  return forBrowser(fresh);
}

/** No count = no good answer: network error, timeout, a status such as 404 of a private repository, or a strange body. */
async function askGitHub(): Promise<Attempt> {
  let response: Response | undefined;
  try {
    response = await fetch(REPOSITORY_URL, {
      headers: { "User-Agent": "tushflix-site", Accept: "application/vnd.github+json" },
      signal: AbortSignal.timeout(GITHUB_TIMEOUT_MS),
    });
    if (!response.ok) return { result: refusal(response) };
    const count = (await response.json<{ stargazers_count?: unknown }>()).stargazers_count;
    return typeof count === "number" && Number.isInteger(count) && count >= 0 ? { result: "ok", count } : { result: "body" };
  } catch (error) {
    if ((error as Error).name === "TimeoutError") return { result: "timeout" };
    return { result: response ? "body" : "network" };
  }
}

/** A 403 or 429 also names what is left of the rate limit. */
function refusal({ status, headers }: Response): string {
  const remaining = status === 403 || status === 429 ? headers.get("x-ratelimit-remaining") : null;
  return remaining === null ? `status ${status}` : `status ${status}, remaining ${remaining}`;
}

function forBrowser(stored: Response): Response {
  const response = new Response(stored.body, stored);
  response.headers.set("Cache-Control", `max-age=${BROWSER_SECONDS}`);
  return response;
}
