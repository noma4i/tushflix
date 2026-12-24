import { describe, expect, it } from "vitest";
// @ts-expect-error text of the file, loaded by Vite
import headers from "../public/_headers?raw";
// @ts-expect-error text of the file, loaded by Vite
import sitemap from "../public/sitemap.xml?raw";

const origin = "https://tushflix.noma4i.com";

// @ts-expect-error resolved by Vite
const html: Record<string, string> = import.meta.glob("../public/**/index.html", { query: "?raw", import: "default", eager: true });
// Only the names: nothing of these is loaded.
// @ts-expect-error resolved by Vite
const files = Object.keys(import.meta.glob("../public/**/*", { query: "?url" })).map((path) => path.slice("../public".length));

const addresses = [...(sitemap as string).matchAll(/<loc>(.*?)<\/loc>/g)].map((m) => m[1]);
const paths = addresses.map((address) => address.slice(origin.length));
const source = (path: string) => html[`../public${path}index.html`];

const all = (page: string, pattern: RegExp) => [...page.matchAll(pattern)].map((m) => m[1]);
const one = (page: string, pattern: RegExp) => {
  const found = all(page, pattern);
  expect(found, String(pattern)).toHaveLength(1);
  return found[0];
};
const menu = (page: string) => one(page, /<nav class="menu wrap"[^>]*>([\s\S]*?)<\/nav>/g);
const links = (part: string) => [...part.matchAll(/<a href="([^"]*)"[^>]*>([^<]*)<\/a>/g)].map((m) => [m[1], m[2]]);

async function hash(script: string) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(script));
  return `'sha256-${btoa(String.fromCharCode(...new Uint8Array(digest)))}'`;
}

describe("site pages", () => {
  it("the sitemap lists exactly the pages of the site", () => {
    const pages = Object.keys(html)
      .map((path) => path.slice("../public".length, -"index.html".length))
      .filter((path) => path !== "/r/");
    expect([...paths].sort()).toEqual(pages.sort());
  });

  it("every title and description is unique", () => {
    for (const pattern of [/<title>(.*?)<\/title>/g, /<meta name="description" content="([^"]*)">/g]) {
      const values = paths.map((path) => one(source(path), pattern));
      expect(new Set(values).size).toBe(paths.length);
    }
  });

  it.each(paths)("%s", async (path) => {
    const page = source(path);
    expect(one(page, /<link rel="canonical" href="([^"]*)">/g)).toBe(origin + path);
    expect(all(page, /<h1[ >]/g)).toHaveLength(1);

    expect(links(menu(page))).toEqual(links(menu(source("/"))));
    expect(links(menu(page)).map(([href]) => href).sort()).toEqual([...paths].sort());
    expect(one(page, /<a href="([^"]*)" aria-current="page">/g)).toBe(path);

    const data = JSON.parse(one(page, /<script type="application\/ld\+json">([\s\S]*?)<\/script>/g));
    if (path !== "/") {
      const trail = one(page, /<ol class="trail">([\s\S]*?)<\/ol>/g);
      const shown = all(trail, /<li>([\s\S]*?)<\/li>/g).map((item) => item.replace(/<[^>]*>/g, ""));
      expect(data["@type"]).toBe("BreadcrumbList");
      expect(data.itemListElement.map((item: { name: string }) => item.name)).toEqual(shown);
      expect(data.itemListElement.map((item: { item: string }) => item.item)).toEqual([`${origin}/`, origin + path]);
    }

    for (const reference of all(page, /(?:href|src|srcset)="([/#][^"]*)"/g)) {
      const [target, id] = reference.split("#");
      const linked = target === "" ? page : source(target);
      expect(linked !== undefined || files.includes(target), reference).toBe(true);
      if (id !== undefined) expect(linked, reference).toContain(` id="${id}"`);
    }

    for (const link of page.match(/<a\s[^>]*href="https:\/\/github\.com\/[^>]*>/g) ?? []) {
      const href = one(link, / href="([^"]*)"/g);
      const kind = href.endsWith(".apk") ? "download_apk"
        : href.endsWith("/releases/latest") ? "open_releases"
        : href.endsWith("/issues") ? "report_problem"
        : "open_github";
      expect(one(link, / data-event="([^"]*)"/g), link).toBe(kind);
      expect(["corner", "hero", "text", "footer"], link).toContain(one(link, / data-place="([^"]*)"/g));
    }

    expect(headers).toContain(await hash(one(page, /<script>([\s\S]*?)<\/script>/g)));
  });
});
