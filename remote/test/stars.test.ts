import { env } from "cloudflare:workers";
import { afterEach, describe, expect, it, vi } from "vitest";
import worker from "../src/index";

let locations = 0;

/** Every test gets its own host, so its own edge cache entry. */
function newSite(): string {
  locations += 1;
  return `https://location-${locations}.test`;
}

function ask(site: string, path = "/api/stars", method = "GET"): Promise<Response> {
  return worker.fetch(new Request(`${site}${path}`, { method }), env);
}

function github(answer: () => Promise<Response>) {
  return vi.spyOn(globalThis, "fetch").mockImplementation(answer);
}

async function expectStars(response: Response, stars: number | null): Promise<void> {
  expect(response.status).toBe(200);
  expect(response.headers.get("Cache-Control")).toBe("max-age=600");
  expect(await response.json()).toEqual({ stars });
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("/api/stars", () => {
  it("gives the number of GitHub and names itself", async () => {
    const calls = github(async () => Response.json({ stargazers_count: 1200 }));
    await expectStars(await ask(newSite()), 1200);
    const [url, init] = calls.mock.calls[0]!;
    expect(url).toBe("https://api.github.com/repos/noma4i/tushflix");
    expect(new Headers(init?.headers).get("User-Agent")).toBe("tushflix-site");
  });

  it("gives 0 for a repository without stars", async () => {
    github(async () => Response.json({ stargazers_count: 0 }));
    await expectStars(await ask(newSite()), 0);
  });

  it("gives no number for a private repository", async () => {
    github(async () => Response.json({ message: "Not Found" }, { status: 404 }));
    await expectStars(await ask(newSite()), null);
  });

  it("gives no number on a network error", async () => {
    github(async () => {
      throw new TypeError("network");
    });
    await expectStars(await ask(newSite()), null);
  });

  it("gives up after 5 s", async () => {
    const short = AbortSignal.timeout(50);
    const timeout = vi.spyOn(AbortSignal, "timeout").mockReturnValue(short);
    vi.spyOn(globalThis, "fetch").mockImplementation(
      (_url, init) =>
        new Promise<Response>((_resolve, reject) => {
          const signal = (init as RequestInit).signal!;
          signal.addEventListener("abort", () => reject(signal.reason));
        }),
    );
    await expectStars(await ask(newSite()), null);
    expect(timeout).toHaveBeenCalledWith(5_000);
  });

  it("answers the second request from the cache, also with a query string", async () => {
    const calls = github(async () => Response.json({ stargazers_count: 7 }));
    const site = newSite();
    await expectStars(await ask(site), 7);
    await expectStars(await ask(site, "/api/stars?again=1"), 7);
    expect(calls).toHaveBeenCalledTimes(1);
  });

  it("keeps an error too", async () => {
    const calls = github(async () => new Response(null, { status: 500 }));
    const site = newSite();
    await expectStars(await ask(site), null);
    await expectStars(await ask(site), null);
    expect(calls).toHaveBeenCalledTimes(1);
  });

  it("takes only GET and leaves other paths as they were", async () => {
    const calls = github(async () => Response.json({ stargazers_count: 7 }));
    expect((await ask(newSite(), "/api/stars", "POST")).status).toBe(405);
    expect((await ask(newSite(), "/api/star")).status).toBe(404);
    expect(calls).not.toHaveBeenCalled();
  });
});
