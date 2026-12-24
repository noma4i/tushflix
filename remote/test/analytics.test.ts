import { afterEach, describe, expect, it, vi } from "vitest";
// @ts-expect-error the site is plain JavaScript
import { track } from "../public/analytics.js";
// @ts-expect-error text of the file, loaded by Vite
import headers from "../public/_headers?raw";
// @ts-expect-error text of the file, loaded by Vite
import promoPage from "../public/index.html?raw";
// @ts-expect-error text of the file, loaded by Vite
import phonePage from "../public/r/index.html?raw";

const sent: [string, object | undefined, unknown][] = [
  ["connect", undefined, {}],
  ["select_tab", { tab: "history" }, { tab: "history" }],
  ["open_folder", { title: "x" }, {}],
  ["open_item", { from: "search", id: 7 }, { from: "search" }],
  ["search", { result: "empty" }, { result: "empty" }],
  ["play", { kind: "resume", result: "failed" }, { kind: "resume", result: "failed" }],
  ["download_apk", { place: "hero" }, { place: "hero" }],
  ["open_releases", { place: "text" }, { place: "text" }],
  ["open_github", { place: "corner", href: "x" }, { place: "corner" }],
  ["report_problem", { place: "footer" }, { place: "footer" }],
  ["show_prompt", undefined, {}],
  ["copy_prompt", undefined, {}],
];

const refused: [string, object | undefined][] = [
  ["select_tab", { tab: "free text" }],
  ["search", undefined],
  ["play", { kind: "movie" }],
  ["unknown", {}],
  ["download_apk", { place: "free text" }],
  ["open_github", {}],
];

async function hash(script: string) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(script));
  return `'sha256-${btoa(String.fromCharCode(...new Uint8Array(digest)))}'`;
}

describe("analytics", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it.each(sent)("%s %o is sent", (name, params, expected) => {
    const gtag = vi.fn();
    vi.stubGlobal("window", { gtag });
    track(name, params);
    expect(gtag.mock.calls).toEqual([["event", name, expected]]);
  });

  it.each(refused)("%s %o is not sent", (name, params) => {
    const gtag = vi.fn();
    vi.stubGlobal("window", { gtag });
    expect(() => track(name, params)).not.toThrow();
    expect(gtag).not.toHaveBeenCalled();
  });

  it.each([
    ["missing", {}],
    ["throwing", { gtag: () => { throw new Error("blocked"); } }],
  ])("a %s tag changes nothing", (_, window) => {
    vi.stubGlobal("window", window);
    expect(track("connect")).toBeUndefined();
  });

  it("the one policy allows exactly the inline scripts of the two pages", async () => {
    const policies = headers.match(/Content-Security-Policy:.*/g);
    expect(policies).toHaveLength(1);
    const scripts = [promoPage, phonePage].flatMap((page: string) => [...page.matchAll(/<script>([\s\S]*?)<\/script>/g)].map((m) => m[1]));
    expect(scripts).toHaveLength(2);
    expect(policies[0].match(/'sha256-[^']+'/g).sort()).toEqual((await Promise.all(scripts.map(hash))).sort());
  });
});
