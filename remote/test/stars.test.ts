import { runInDurableObject } from "cloudflare:test";
import { env } from "cloudflare:workers";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import worker, { type Env } from "../src/index";
import { STARS_NAME } from "../src/stars";

const MINUTE_MS = 60 * 1000;

let locations = 0;

/** Every test gets its own host, so its own edge cache entry. */
function newSite(): string {
  locations += 1;
  return `https://location-${locations}.test`;
}

function ask(site: string, path = "/api/stars", method = "GET", bindings: Env = env): Promise<Response> {
  return worker.fetch(new Request(`${site}${path}`, { method }), bindings);
}

function github(answer: () => Promise<Response>) {
  return vi.spyOn(globalThis, "fetch").mockImplementation(answer);
}

const count = (stars: number) => async () => Response.json({ stargazers_count: stars });

const status = (code: number, headers: Record<string, string> = {}) => async () => new Response(null, { status: code, headers });

async function offline(): Promise<Response> {
  throw new TypeError("network");
}

async function expectStars(response: Response, stars: number | null, attempt?: string): Promise<void> {
  expect(response.status).toBe(200);
  expect(response.headers.get("Cache-Control")).toBe("max-age=600");
  if (attempt !== undefined) expect(response.headers.get("X-Stars-Attempt")).toBe(attempt);
  expect(await response.json()).toEqual({ stars });
}

/** The count has 1 owner for all locations, so every test starts it empty. */
beforeEach(async () => {
  await runInDurableObject(env.STARS.getByName(STARS_NAME), (_, state) => state.storage.deleteAll());
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe("/api/stars", () => {
  it("gives the number of GitHub and names itself", async () => {
    const calls = github(count(1200));
    await expectStars(await ask(newSite()), 1200, "ok");
    const [url, init] = calls.mock.calls[0]!;
    expect(url).toBe("https://api.github.com/repos/noma4i/tushflix");
    expect(new Headers(init?.headers).get("User-Agent")).toBe("tushflix-site");
  });

  it("gives 0 for a repository without stars", async () => {
    github(count(0));
    await expectStars(await ask(newSite()), 0, "ok");
  });

  it.each([
    ["a private repository", status(404), "status 404"],
    ["a rate limit", status(403, { "x-ratelimit-remaining": "0" }), "status 403, remaining 0"],
    ["too many requests", status(429, { "x-ratelimit-remaining": "12" }), "status 429, remaining 12"],
    ["a server error with a rate limit header", status(500, { "x-ratelimit-remaining": "12" }), "status 500"],
    ["a network error", offline, "network"],
    ["a body that is not JSON", async () => new Response("<html>"), "body"],
    ["a body without the count", async () => Response.json({ stargazers_count: "2" }), "body"],
  ])("gives no number after %s and names it", async (_, answer, attempt) => {
    github(answer);
    await expectStars(await ask(newSite()), null, attempt);
  });

  it("gives up after 5 s", async () => {
    const real = AbortSignal.timeout.bind(AbortSignal);
    const timeout = vi.spyOn(AbortSignal, "timeout").mockImplementation(() => real(50));
    vi.spyOn(globalThis, "fetch").mockImplementation(
      (_url, init) =>
        new Promise<Response>((_resolve, reject) => {
          const signal = (init as RequestInit).signal!;
          signal.addEventListener("abort", () => reject(signal.reason));
        }),
    );
    await expectStars(await ask(newSite()), null, "timeout");
    expect(timeout).toHaveBeenCalledWith(5_000);
  });

  it("keeps the number after a failure", async () => {
    const clock = vi.spyOn(Date, "now").mockReturnValue(Date.now());
    github(count(2));
    await expectStars(await ask(newSite()), 2, "ok");
    clock.mockReturnValue(Date.now() + 60 * MINUTE_MS);
    github(offline);
    await expectStars(await ask(newSite()), 2, "network");
    await expectStars(await ask(newSite()), 2, "network");
  });

  it.each([
    ["success", count(2), 60],
    ["failure", status(500), 10],
  ])("asks again %s only when due", async (_, answer, minutes) => {
    const start = Date.now();
    const clock = vi.spyOn(Date, "now").mockReturnValue(start);
    const calls = github(answer);
    await ask(newSite());
    clock.mockReturnValue(start + minutes * MINUTE_MS - 1);
    await ask(newSite());
    expect(calls).toHaveBeenCalledTimes(1);
    clock.mockReturnValue(start + minutes * MINUTE_MS);
    await ask(newSite());
    expect(calls).toHaveBeenCalledTimes(2);
  });

  it("sends 1 request to GitHub for parallel callers", async () => {
    const calls = github(async () => {
      await new Promise((resolve) => setTimeout(resolve, 100));
      return Response.json({ stargazers_count: 7 });
    });
    const answers = await Promise.all([ask(newSite()), ask(newSite()), ask(newSite())]);
    for (const answer of answers) await expectStars(answer, 7, "ok");
    expect(calls).toHaveBeenCalledTimes(1);
  });

  it("gives no number and caches nothing when the owner of the count fails", async () => {
    github(count(7));
    const site = newSite();
    const broken = { ...env, STARS: { getByName: () => ({ read: () => Promise.reject(new Error("down")) }) } };
    const response = await ask(site, "/api/stars", "GET", broken as unknown as Env);
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(await response.json()).toEqual({ stars: null });
    await expectStars(await ask(site), 7);
  });

  it("answers the second request from the cache, also with a query string", async () => {
    const calls = github(count(7));
    const site = newSite();
    await expectStars(await ask(site), 7);
    await expectStars(await ask(site, "/api/stars?again=1"), 7);
    expect(calls).toHaveBeenCalledTimes(1);
  });

  it("takes only GET and leaves other paths as they were", async () => {
    const calls = github(count(7));
    expect((await ask(newSite(), "/api/stars", "POST")).status).toBe(405);
    expect((await ask(newSite(), "/api/star")).status).toBe(404);
    expect(calls).not.toHaveBeenCalled();
  });
});
