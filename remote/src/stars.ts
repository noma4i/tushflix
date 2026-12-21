/**
 * Star count of the repository for the promo page, so the browser of a visitor never contacts GitHub.
 * The edge cache of each location keeps the GitHub request down to one an hour, one in 10 minutes after an error.
 */

const REPOSITORY_URL = "https://api.github.com/repos/noma4i/tushflix";
const GITHUB_TIMEOUT_MS = 5_000;
const EDGE_SECONDS = 3_600;
const EDGE_ERROR_SECONDS = 600;
const BROWSER_SECONDS = 600;

export async function stars(request: Request): Promise<Response> {
  if (request.method !== "GET") return new Response(null, { status: 405, headers: { Allow: "GET" } });
  // A fixed key: a query string must not get past the cache.
  const key = new URL("/api/stars", request.url).toString();
  const cached = await caches.default.match(key);
  if (cached) return forBrowser(cached);
  const count = await askGitHub();
  const fresh = Response.json(
    { stars: count ?? null },
    { headers: { "Cache-Control": `max-age=${count === undefined ? EDGE_ERROR_SECONDS : EDGE_SECONDS}` } },
  );
  await caches.default.put(key, fresh.clone());
  return forBrowser(fresh);
}

/** Undefined = no answer: network error, timeout, a status such as 404 of a private repository, or a strange body. */
async function askGitHub(): Promise<number | undefined> {
  try {
    const response = await fetch(REPOSITORY_URL, {
      headers: { "User-Agent": "tushflix-site", Accept: "application/vnd.github+json" },
      signal: AbortSignal.timeout(GITHUB_TIMEOUT_MS),
    });
    if (!response.ok) return undefined;
    const count = (await response.json<{ stargazers_count?: unknown }>()).stargazers_count;
    return typeof count === "number" && Number.isInteger(count) && count >= 0 ? count : undefined;
  } catch {
    return undefined;
  }
}

function forBrowser(stored: Response): Response {
  const response = new Response(stored.body, stored);
  response.headers.set("Cache-Control", `max-age=${BROWSER_SECONDS}`);
  return response;
}
